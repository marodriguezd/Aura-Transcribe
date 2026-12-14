package com.marodriguezd.auratranscribe;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.core.content.IntentCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class LiveSubtitleService extends Service {
    private static final String TAG = "LiveSubtitleService";
    public static final String ACTION_START = "com.marodriguezd.auratranscribe.START_SUBTITLES";
    public static final String ACTION_STOP = "com.marodriguezd.auratranscribe.STOP_SUBTITLES";
    private static final String CHANNEL_ID = "LiveSubtitlesChannel";
    private static final int NOTIFICATION_ID = 12345;

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    private MediaProjectionManager mProjectionManager;
    private MediaProjection mMediaProjection;
    private AudioRecord mAudioRecord;
    private Thread mAudioThread;
    private volatile boolean isRecording = false;
    /** Session generation of the audio loop; bumped on every stop. */
    private volatile int mAudioGeneration;
    /**
     * True while a subtitle session exists, live or with its capture loop
     * already dead: set at session start and cleared by the one effective
     * stop. Guards the session start against stacking a second window and
     * translator on a live or zombie session, and makes the stop
     * idempotent (one native cleanup per session).
     */
    private volatile boolean mSessionActive;
    /**
     * Generation of the current subtitle session for the native
     * callbacks; bumped on every start and every effective stop, so a
     * callback enqueued by a dead session is dropped after a restart.
     */
    private volatile int mSessionGeneration;

    private final Object mAudioLock = new Object();
    private WindowManager mWindowManager;
    private View mOverlayView;
    private TextView mSubtitleText;
    private Handler mMainHandler;

    @Override
    public void onCreate() {
        super.onCreate();
        mMainHandler = new Handler(Looper.getMainLooper());
        mProjectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;

        if (ACTION_START.equals(intent.getAction())) {
            int code = intent.getIntExtra("code", 0);
            Intent data = IntentCompat.getParcelableExtra(intent, "data", Intent.class);

            if (code == 0 || data == null) {
                Log.e(TAG, "Missing or invalid extras for media projection");
                stopSelf();
                return START_NOT_STICKY;
            }

            // Android 14+ requires the mediaProjection foreground service to be
            // running before the projection is obtained from the consent token.
            try {
                Notification notification = createNotification();
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION_ID, notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                } else {
                    startForeground(NOTIFICATION_ID, notification);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to start foreground service", e);
                stopSelf();
                return START_NOT_STICKY;
            }

            if (!obtainMediaProjection(code, data)) {
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not stop the foreground service", e);
                }
                releaseProjection();
                stopSelf();
                return START_NOT_STICKY;
            }

            startSubtitleSession();
        } else if (ACTION_STOP.equals(intent.getAction())) {
            stopSubtitleSession();
            stopSelf();
        }

        return START_NOT_STICKY;
    }

    private boolean obtainMediaProjection(int code, Intent data) {
        if (mMediaProjection != null) return true;
        MediaProjection projection;
        try {
            projection = mProjectionManager.getMediaProjection(code, data);
        } catch (SecurityException e) {
            Log.e(TAG, "MediaProjection consent rejected", e);
            return false;
        } catch (RuntimeException e) {
            Log.e(TAG, "Could not obtain MediaProjection", e);
            return false;
        }
        if (projection == null) {
            Log.e(TAG, "MediaProjection was null");
            return false;
        }
        mMediaProjection = projection;

        mMediaProjection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                mMainHandler.post(() -> {
                    stopSubtitleSession();
                    stopSelf();
                });
            }
        }, mMainHandler);
        return true;
    }

    private void releaseProjection() {
        if (mMediaProjection != null) {
            try {
                mMediaProjection.stop();
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not stop MediaProjection", e);
            }
            mMediaProjection = null;
        }
    }

    private void startSubtitleSession() {
        if (mSessionActive) return;
        mSessionActive = true;
        mSessionGeneration++;

        initNative(this);
        if (!setupOverlay()) {
            // Without the overlay there is no on-screen close button:
            // never capture audio the user cannot see running.
            Log.e(TAG, "Subtitle overlay could not be attached; not starting capture");
            stopSubtitleSession();
            stopSelf();
            return;
        }

        mSrtLog.clear();
        mSrtSessionStartMs = SystemClock.elapsedRealtime();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startAudioCapture();
        } else {
            Log.e(TAG, "Live subtitles require Android 10 (API 29)+");
            stopSubtitleSession();
            stopSelf();
        }
    }

    private void stopSubtitleSession() {
        // Idempotent: releasing the projection fires its own onStop,
        // which posts a second stop, and onDestroy stops again. Only the
        // first call per session tears anything down, so the native
        // cleanup runs exactly once per session; the projection's own
        // onStop still lands here while the session is active and does
        // dismantle it.
        if (!mSessionActive) return;
        mSessionActive = false;
        mSessionGeneration++;
        flushSrtSession();
        isRecording = false;
        stopAudioCapture();
        resetTranslationState();
        mSubtitleSourceLanguage = SubtitleTranslationTargets.AUTO;
        mSessionResolvedSourceCode = null;
        if (mTranslator != null) {
            mTranslator.cancelAll();
            mTranslator = null;
        }
        removeOverlay();
        cleanupNative();
    }

    /** Records one finalized caption in the session's SRT log (main thread). */
    private void logFinalizedCue(String text) {
        long start = mSrtSessionStartMs;
        if (start == 0L || text == null) return;
        mSrtLog.add(SystemClock.elapsedRealtime() - start, text);
    }

    /**
     * Renders the finished session's SRT log to the store file the subtitle
     * screen offers to save. Runs on session stop; a no-op when the session
     * produced no finalized captions (including the start-failure paths that
     * also pass through stopSubtitleSession). The write itself is handed to
     * a short-lived thread so stopping never blocks on disk.
     */
    private void flushSrtSession() {
        long start = mSrtSessionStartMs;
        mSrtSessionStartMs = 0;
        if (start == 0L || mSrtLog.isEmpty()) {
            mSrtLog.clear();
            return;
        }
        long endMs = SystemClock.elapsedRealtime() - start;
        String srt = SrtFormatter.format(mSrtLog.buildCues(endMs));
        mSrtLog.clear();
        if (srt.isEmpty()) return;
        File target = SubtitleSrtStore.file(this);
        new Thread(() -> {
            try (OutputStream out = new FileOutputStream(target, false)) {
                out.write(srt.getBytes(StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Could not store the session subtitles", e);
            }
        }, "subtitle-srt-save").start();
    }

    private void stopAudioCapture() {
        // Invalidate the running loop's generation first: a thread
        // still blocked in read() when a new session starts must exit
        // instead of pushing the old session's audio into the new one.
        synchronized (mAudioLock) {
            mAudioGeneration = SubtitleAudioLoop.nextGeneration(mAudioGeneration);
        }
        AudioRecord record;
        Thread thread;
        synchronized (mAudioLock) {
            record = mAudioRecord;
            thread = mAudioThread;
        }
        stopQuietly(record);
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (SubtitleAudioLoop.mayReleaseRecord(thread)) {
            AudioRecord toRelease = null;
            synchronized (mAudioLock) {
                if (mAudioThread == thread) mAudioThread = null;
                if (mAudioRecord == record) {
                    mAudioRecord = null;
                    toRelease = record;
                }
            }
            releaseRecord(toRelease);
        }
        releaseProjection();
    }

    /** Clears every in-flight translation and the text built from it. */
    private void resetTranslationState() {
        mTranslationQueue.reset();
        mUtteranceGeneration++;
        mCaptionBuffer.clear();
        mLastPartial = "";
        mLastTranslatedPartial = "";
        mLastPartialSource = "";
        mPendingPartialSource = null;
        mPartialBusy = false;
        mTranslationFallbackToOriginal = false;
        mTranslationUnavailableNotified = false;
        if (mSubtitleContextWindow != null) mSubtitleContextWindow.clearCache();
        if (mDisplayStabilizer != null) {
            mDisplayStabilizer.resetUtterance();
            mDisplayStabilizer.resetWindow();
        }
    }

    private static void stopQuietly(AudioRecord record) {
        if (record == null) return;
        try {
            if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) record.stop();
        } catch (Exception ignored) {
        }
    }

    private static void releaseRecord(AudioRecord record) {
        if (record == null) return;
        stopQuietly(record);
        try {
            record.release();
        } catch (Exception ignored) {
        }
    }

    /** @return false when the overlay window could not be attached. */
    private boolean setupOverlay() {
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        LayoutInflater inflater = LayoutInflater.from(this);

        mOverlayView = inflater.inflate(R.layout.service_subtitle, null);

        mMaxLines = SubtitlePrefs.getMaxLines(this);
        mSubtitleText = mOverlayView.findViewById(R.id.subs_text);
        mSubtitleText.setText(getString(R.string.subs_waiting_for_audio));

        mCommitted.clear();
        mWindowStartAbs = 0;
        mDisplayedEndAbs = 0;

        mTranslationTarget = SubtitlePrefs.getTranslationTarget(this);
        mModelLanguage = MarkerFileHelper.readString(this, MarkerStore.MODEL_LANGUAGE, "auto");
        mSubtitleSourceLanguage = SubtitlePrefs.getSourceLanguage(this);
        mSessionResolvedSourceCode = null;
        mSubtitleContextWindow = new SubtitleContextWindow();
        mDisplayStabilizer = new SubtitleDisplayStabilizer();
        mLastPartialTranslateTimeMs = 0L;
        resetTranslationState();
        mTranslationMode = !SubtitleTranslationTargets.AUTO.equals(mTranslationTarget);
        mTranslator = mTranslationMode ? new OnDeviceSubtitleTranslator() : null;

        View closeBtn = mOverlayView.findViewById(R.id.btn_close_subs);
        closeBtn.setOnClickListener(v -> {
            Intent stopIntent = new Intent(this, LiveSubtitleService.class);
            stopIntent.setAction(ACTION_STOP);
            startService(stopIntent);
        });
        int layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        params.y = SubtitlePrefs.getOverlayY(this);

        try {
            mWindowManager.addView(mOverlayView, params);
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to attach subtitle overlay window", e);
            mOverlayView = null;
            mSubtitleText = null;
            return false;
        }
        makeOverlayDraggable(params);
        return true;
    }

    private void makeOverlayDraggable(WindowManager.LayoutParams params) {
        mOverlayView.setOnTouchListener(new View.OnTouchListener() {
            private float downRawY;
            private int downParamsY;

            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                switch (event.getAction()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downRawY = event.getRawY();
                        downParamsY = params.y;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        int maxY = getResources().getDisplayMetrics().heightPixels
                                - mOverlayView.getHeight();
                        params.y = Math.max(0, Math.min(maxY,
                                downParamsY + (int) (downRawY - event.getRawY())));
                        if (mOverlayView != null) {
                            try {
                                mWindowManager.updateViewLayout(mOverlayView, params);
                            } catch (RuntimeException e) {
                                Log.w(TAG, "updateViewLayout failed while dragging subtitle overlay", e);
                            }
                        }
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:

                        v.performClick();
                        SubtitlePrefs.setOverlayY(LiveSubtitleService.this, params.y);
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        SubtitlePrefs.setOverlayY(LiveSubtitleService.this, params.y);
                        return true;
                }
                return false;
            }
        });
    }

    private void removeOverlay() {
        if (mOverlayView != null && mWindowManager != null) {
            try {
                mWindowManager.removeView(mOverlayView);
            } catch (RuntimeException e) {
                Log.w(TAG, "Failed to remove subtitle overlay window", e);
            }
            mOverlayView = null;
        }

        mSubtitleText = null;
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    // MediaProjection captures internal audio only after explicit consent, with RECORD_AUDIO held.
    @SuppressLint("MissingPermission")
    private void startAudioCapture() {
        Log.d(TAG, "Starting audio capture. MediaProjection: " + mMediaProjection);
        if (mMediaProjection == null) {
            Log.e(TAG, "MediaProjection is null, cannot capture audio");
            abandonCapture();
            return;
        }
        try {
            final AudioRecord record = buildCaptureRecord();
            synchronized (mAudioLock) {
                mAudioRecord = record;
            }
            if (!ensureRecordingStarted(record)) return;
        } catch (Exception e) {
            Log.e(TAG, "Error starting AudioRecord", e);
            abandonCapture();
            return;
        }
        Log.d(TAG, "AudioRecord started successfully");
        startAudioThread();
    }

    // Playback capture is API 29+; startAudioCapture is only reached after the
    // projection setup has already required Q.
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private AudioRecord buildCaptureRecord() {
        AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(mMediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build();
        int sampleRate = 16000;
        int channelConfig = AudioFormat.CHANNEL_IN_MONO;
        int audioFormat = AudioFormat.ENCODING_PCM_16BIT;
        int minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat);
        int bufferSize = Math.max(minBufferSize, 16000);
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(audioFormat)
                .setSampleRate(sampleRate)
                .setChannelMask(channelConfig)
                .build();
        return new AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setAudioPlaybackCaptureConfig(config)
                .build();
    }

    private boolean ensureRecordingStarted(AudioRecord record) {
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialize");
            abandonCapture();
            return false;
        }
        record.startRecording();
        if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            Log.e(TAG, "AudioRecord failed to start recording. State: "
                    + record.getRecordingState());
            abandonCapture();
            return false;
        }
        return true;
    }

    private void startAudioThread() {
        final int generation;
        synchronized (mAudioLock) {
            generation = mAudioGeneration;
        }
        final Thread audioThread = new Thread(() -> audioLoop(generation));
        synchronized (mAudioLock) {
            mAudioThread = audioThread;
            isRecording = true;
        }
        audioThread.start();
    }

    private void abandonCapture() {
        stopSubtitleSession();
        stopSelf();
    }

    private void audioLoop(int generation) {
        Log.d(TAG, "Starting audio loop");
        final int bufferSize = 1024;
        final short[] buffer = new short[bufferSize];
        final float[] floatBuffer = new float[bufferSize];
        int totalRead = 0;
        final AudioRecord record;
        synchronized (mAudioLock) {
            record = mAudioRecord;
        }

        try {
            if (record == null) {
                Log.e(TAG, "Audio loop started without an AudioRecord");
            }
            while (record != null
                    && SubtitleAudioLoop.shouldContinue(isRecording, generation, mAudioGeneration)) {
                final int read;
                try {
                    read = record.read(buffer, 0, bufferSize);
                } catch (Throwable t) {
                    Log.w(TAG, "Audio read stopped", t);
                    break;
                }
                if (read > 0) {
                    totalRead += read;
                    if (BuildConfig.DEBUG && totalRead % (16000 * 5) < read) {
                        Log.d(TAG, "Reading audio... Total samples: " + totalRead);
                    }

                    SubtitleAudioLoop.toNormalizedFloats(buffer, read, floatBuffer);
                    pushAudio(floatBuffer, read);
                } else if (read < 0) {
                    Log.e(TAG, "Audio read error: " + read);
                    break;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Audio loop stopped", t);
        } finally {
            releaseRecord(record);
            synchronized (mAudioLock) {
                if (mAudioRecord == record) mAudioRecord = null;
                if (mAudioThread == Thread.currentThread()) {
                    mAudioThread = null;
                    isRecording = false;
                }
            }
            Log.d(TAG, "Audio loop finished");
            onAudioLoopEnded();
        }
    }

    /**
     * The capture loop has ended. If it died on its own — no stop ran, so
     * the session is still marked active with nothing recording — the
     * session is a zombie: overlay window up, MediaProjection held,
     * foreground service running and native state never cleaned up. Tear
     * it down here. A stop already in course has cleared the active
     * flag, and a restarted session is recording again, so both make
     * this a no-op.
     */
    private void onAudioLoopEnded() {
        mMainHandler.post(() -> {
            if (!mSessionActive || isRecording) return;
            Log.w(TAG, "Audio loop ended without a session stop; tearing the session down");
            stopSubtitleSession();
            stopSelf();
        });
    }

    private final CommittedTranscript mCommitted = new CommittedTranscript();
    private long mWindowStartAbs = 0;
    private int mMaxLines = SubtitlePrefs.DEFAULT_MAX_LINES;
    private long mDisplayedEndAbs = 0;
    private boolean mTranslationMode = false;
    private String mTranslationTarget = SubtitleTranslationTargets.AUTO;
    private String mModelLanguage = "auto";
    private String mSubtitleSourceLanguage = SubtitleTranslationTargets.AUTO;
    private String mSessionResolvedSourceCode = null;
    private SubtitleTranslator mTranslator;
    private SubtitleContextWindow mSubtitleContextWindow;
    private SubtitleDisplayStabilizer mDisplayStabilizer;
    private String mLastTranslatedPartial = "";
    private String mLastPartialSource = "";
    private long mLastPartialTranslateTimeMs = 0L;
    private String mPendingPartialSource = null;
    private boolean mPartialBusy = false;
    private boolean mTranslationFallbackToOriginal = false;
    private final CaptionSegmentBuffer mCaptionBuffer = new CaptionSegmentBuffer();
    // SRT export of the session: finalized captions only, logged with their
    // offset from the session start (the native callback carries no
    // timestamps). Display state is never derived from this log.
    private final SubtitleCueLog mSrtLog = new SubtitleCueLog();
    private volatile long mSrtSessionStartMs = 0;
    private final SubtitleTranslationQueue mTranslationQueue = new SubtitleTranslationQueue();
    private int mUtteranceGeneration = 0;
    private String mLastPartial = "";
    private boolean mTranslationUnavailableNotified = false;
    /**
     * Mirrors FloatingOverlayService.postForSession: the runnable is
     * dropped unless the session generation captured at callback time is
     * still the current one when it runs, so a final or partial enqueued
     * just before a stop cannot land on a quickly restarted session.
     */
    private void postForSession(int sessionGeneration, Runnable body) {
        if (sessionGeneration != mSessionGeneration) return;
        mMainHandler.post(() -> {
            if (sessionGeneration != mSessionGeneration) return;
            body.run();
        });
    }

    public void onStatusUpdate(String status) {
        final int gen = mSessionGeneration;
        postForSession(gen, () -> {
            if (mSubtitleText == null || status == null || status.isEmpty()) return;
            if (status.startsWith("Error")) {
                // The raw engine error is free-form English: the caption
                // view shows the localised problem line and the raw text
                // goes to the log.
                Log.w(TAG, "Engine reported a subtitle problem: " + status);
                mSubtitleText.setText(getString(R.string.subs_status_problem));
            }
        });
    }

    public void onSubtitleText(String text, boolean isFinal) {
        final int gen = mSessionGeneration;
        postForSession(gen, () -> {
            if (mSubtitleText == null) return;
            if (isFinal) {
                if (text.isEmpty()) return;

                if (mTranslationMode) {
                    mLastPartial = "";
                    onFinalTranslated(text);
                } else {
                    mCommitted.append(text);
                    logFinalizedCue(text);
                    updateDisplay("");
                }
            } else {
                if (mTranslationMode) {
                    mLastPartial = text;
                    onPartialTranslated(text);
                    renderTranslatedCaption("");
                } else {
                    updateDisplay(text);
                }
            }
        });
    }

    private void onFinalTranslated(String text) {
        if (text == null || text.trim().isEmpty()) return;
        mUtteranceGeneration++;
        if (mTranslationFallbackToOriginal
                || SubtitleTextMetrics.isPunctuationOnly(text)
                || !mTranslationQueue.canEnqueue()) {
            commitUntranslated(text);
            return;
        }
        long now = System.currentTimeMillis();
        resolveSource(text);
        String sourceCode = mSessionResolvedSourceCode;
        String targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget);

        String contextPrefix = mSubtitleContextWindow.effectiveContextPrefix(sourceCode, now);
        String cached = mSubtitleContextWindow.getCached(sourceCode, targetCode,
                contextPrefix, text);

        if (mTranslationQueue.isEmpty() && !mTranslationQueue.isBusy()
                && (cached != null || (mLastPartialSource.equals(text)
                        && !mLastTranslatedPartial.isEmpty()))) {
            String translated = (cached != null) ? cached : mLastTranslatedPartial;
            mLastPartialSource = "";
            mLastTranslatedPartial = "";
            mPendingPartialSource = null;
            mSubtitleContextWindow.recordFinal(text, translated, sourceCode, now);
            mCaptionBuffer.add(translated, true);
            logFinalizedCue(translated);
            if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
            renderTranslatedCaption("");
            return;
        }

        mLastPartial = "";
        mLastPartialSource = "";
        mPendingPartialSource = null;
        enqueueTranslation(text);
        renderTranslatedCaption("");
    }

    /** Commits a final line as-is: it cannot or does not need to be translated. */
    private void commitUntranslated(String text) {
        mLastPartialSource = "";
        mLastTranslatedPartial = "";
        mPendingPartialSource = null;
        mCaptionBuffer.add(text, true);
        logFinalizedCue(text);
        if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
        resolveSource(text);
        mSubtitleContextWindow.recordFinal(text, text,
                mSessionResolvedSourceCode, System.currentTimeMillis());
        renderTranslatedCaption("");
    }

    private String stabilized(String text) {
        return (mDisplayStabilizer != null) ? mDisplayStabilizer.stabilize(text) : text;
    }

    private void onPartialTranslated(String text) {
        if (text == null || text.trim().isEmpty()) return;
        if (mTranslationFallbackToOriginal) {
            mLastTranslatedPartial = text;
            return;
        }
        if (!SubtitleTextMetrics.hasMeaningfulGrowth(text, mLastPartialSource)) return;
        long now = System.currentTimeMillis();
        resolveSource(text);
        String sourceCode = mSessionResolvedSourceCode;
        String targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget);
        String contextPrefix = mSubtitleContextWindow.effectiveContextPrefix(sourceCode, now);
        String cached = mSubtitleContextWindow.getCached(sourceCode, targetCode,
                contextPrefix, text);
        if (cached != null) {
            mLastTranslatedPartial = stabilized(cached);
            mLastPartialSource = text;
            return;
        }
        long sinceLast = now - mLastPartialTranslateTimeMs;
        SubtitlePartialPolicy.Action action = SubtitlePartialPolicy.decide(mPartialBusy, sinceLast);
        if (action == SubtitlePartialPolicy.Action.WAIT) {
            mPendingPartialSource = text;
            return;
        }
        if (action == SubtitlePartialPolicy.Action.DEFER) {
            mPendingPartialSource = text;
            final String pending = text;
            final int gen = mTranslationQueue.generation();
            mMainHandler.postDelayed(() -> {
                if (gen != mTranslationQueue.generation() || mSubtitleText == null) return;
                if (mPendingPartialSource == pending) {
                    mPendingPartialSource = null;
                    onPartialTranslated(pending);

                    renderTranslatedCaption("");
                }
            }, SubtitlePartialPolicy.deferDelayMs(sinceLast));
            return;
        }
        triggerPartialTranslation(text, sourceCode, targetCode, contextPrefix, now);
    }

    private void triggerPartialTranslation(String text, String sourceCode,
                                           String targetCode, String contextPrefix, long now) {
        mPartialBusy = true;
        mLastPartialSource = text;
        mLastPartialTranslateTimeMs = now;
        mPendingPartialSource = null;
        final int gen = mTranslationQueue.generation();
        final int uttGen = mUtteranceGeneration;

        final String payload = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.buildPayload(text, sourceCode, now)
                : text;
        mTranslator.translate(payload, sourceCode, targetCode, new SubtitleTranslator.Callback() {
            @Override
            public void onSuccess(String translated) {
                mMainHandler.post(() -> {
                    if (gen != mTranslationQueue.generation()) return;
                    mPartialBusy = false;
                    if (uttGen != mUtteranceGeneration) {
                        drainPendingPartial();
                        return;
                    }
                    mLastTranslatedPartial = stabilized(extractedTranslation(
                            translated, sourceCode, targetCode, contextPrefix, text));
                    renderTranslatedCaption("");
                    drainPendingPartial();
                });
            }

            @Override
            public void onFailure(Throwable error) {
                mMainHandler.post(() -> {
                    if (gen != mTranslationQueue.generation()) return;
                    mPartialBusy = false;
                    if (uttGen == mUtteranceGeneration) {
                        mLastTranslatedPartial = text;
                        renderTranslatedCaption("");
                    }
                    drainPendingPartial();
                });
            }

            @Override
            public void onUnavailable() {
                mMainHandler.post(() -> {
                    if (gen != mTranslationQueue.generation()) return;
                    markTranslationUnavailable();
                });
            }
        });
    }

    private void resolveSource(String text) {
        String sc = SourceLanguageResolver.resolve(text, mSubtitleSourceLanguage,
                mModelLanguage, mSessionResolvedSourceCode);
        if (sc != null) mSessionResolvedSourceCode = sc;
    }

    private void enqueueTranslation(String text) {
        mTranslationQueue.enqueue(text);
        pumpTranslationQueue();
    }

    private void pumpTranslationQueue() {
        if (mTranslator == null) return;
        final SubtitleTranslationQueue.Job job = mTranslationQueue.begin();
        if (job == null) return;
        final String sourceCode = SourceLanguageResolver.resolve(
                job.text, mSubtitleSourceLanguage, mModelLanguage, mSessionResolvedSourceCode);
        if (sourceCode != null) mSessionResolvedSourceCode = sourceCode;
        final String targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget);
        final long now = System.currentTimeMillis();
        final String contextPrefix = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.effectiveContextPrefix(sourceCode, now) : "";

        final String cached = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.getCached(sourceCode, targetCode, contextPrefix, job.text)
                : null;
        if (cached != null) {
            mMainHandler.post(() -> applyTranslation(job, cached));
            return;
        }
        final String payload = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.buildPayload(job.text, sourceCode, now)
                : job.text;
        mTranslator.translate(payload, sourceCode, targetCode, new SubtitleTranslator.Callback() {
            @Override
            public void onSuccess(String translated) {
                mMainHandler.post(() -> {
                    if (!mTranslationQueue.isCurrent(job)) {
                        // Stale callback from a dead session: it must
                        // neither apply anything nor release the new
                        // session's queue lock — finish() only frees the
                        // lock for the current job.
                        mTranslationQueue.finish(job);
                        pumpTranslationQueue();
                        return;
                    }
                    applyTranslation(job, extractedTranslation(
                            translated, sourceCode, targetCode, contextPrefix, job.text));
                });
            }

            @Override
            public void onFailure(Throwable error) {
                mMainHandler.post(() -> {
                    if (!mTranslationQueue.isCurrent(job)) {
                        mTranslationQueue.finish(job);
                        pumpTranslationQueue();
                        return;
                    }
                    applyTranslation(job, job.text);
                });
            }

            @Override
            public void onUnavailable() {
                mMainHandler.post(() -> {
                    if (!mTranslationQueue.isCurrent(job)) return;
                    markTranslationUnavailable();
                });
            }
        });
    }

    private String extractedTranslation(String translated, String sourceCode, String targetCode,
                                        String contextPrefix, String text) {
        String extracted = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.extractTranslated(translated)
                : (translated == null ? "" : translated.trim());
        if (mSubtitleContextWindow != null) {
            mSubtitleContextWindow.putCached(sourceCode, targetCode, contextPrefix, text, extracted);
        }
        return extracted;
    }

    private void drainPendingPartial() {
        String pending = mPendingPartialSource;
        mPendingPartialSource = null;
        if (pending != null) onPartialTranslated(pending);
    }

    private void markTranslationUnavailable() {
        mTranslationFallbackToOriginal = true;
        if (mTranslationUnavailableNotified) return;
        mTranslationUnavailableNotified = true;
        UiNotify.longToast(this, R.string.subs_translation_unavailable);
    }

    private void applyTranslation(SubtitleTranslationQueue.Job job, String translated) {
        if (!mTranslationQueue.finish(job)) {
            pumpTranslationQueue();
            return;
        }
        resolveSource(job.text);
        if (mSubtitleContextWindow != null) {
            mSubtitleContextWindow.recordFinal(job.text, translated,
                    mSessionResolvedSourceCode, System.currentTimeMillis());
        }
        mLastPartialSource = "";
        mLastTranslatedPartial = "";
        mPendingPartialSource = null;
        mCaptionBuffer.add(translated, true);
        logFinalizedCue(translated);
        if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
        renderTranslatedCaption("");
        pumpTranslationQueue();
    }

    private void renderTranslatedCaption(String partial) {
        if (mSubtitleText == null) return;
        StringBuilder full = new StringBuilder(mCaptionBuffer.text());
        String tail = partial.isEmpty() ? mLastTranslatedPartial : partial;
        boolean hasTail = !tail.isEmpty();
        int tailStart = full.length();
        if (hasTail) full.append(tail);
        String text = full.toString();
        if (text.isEmpty()) {
            mSubtitleText.setText("");
            return;
        }

        int start = CaptionWindow.visibleStart(text, mCaptionBuffer.windowStart());
        mCaptionBuffer.setWindowStart(start);
        String visible = text.substring(start);
        int tailVisibleStart = CaptionWindow.tailIndex(tailStart, start);

        if (mMaxLines > 0) {
            int cut = overflowCut(visible);
            if (cut > 0) {
                start = CaptionWindow.advance(start, cut, text.length());
                mCaptionBuffer.setWindowStart(start);
                visible = text.substring(start);
                tailVisibleStart = CaptionWindow.tailIndex(tailStart, start);
            }
        }

        if (!hasTail || tailVisibleStart < 0 || tailVisibleStart >= visible.length()) {
            mSubtitleText.setText(visible);
            return;
        }

        android.text.SpannableStringBuilder ssb = new android.text.SpannableStringBuilder(visible);
        int tailLen = Math.min(tail.length(), visible.length() - tailVisibleStart);
        if (tailLen > 0) {
            int baseColor = mSubtitleText.getCurrentTextColor();
            int partialColor = SubtitleDisplayStabilizer.withPartialAlpha(baseColor);
            ssb.setSpan(new android.text.style.ForegroundColorSpan(partialColor),
                    tailVisibleStart, tailVisibleStart + tailLen,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        mSubtitleText.setText(ssb);
    }

    private void updateDisplay(String partial) {
        String full = partial.isEmpty()
                ? mCommitted.text()
                : (mCommitted.length() == 0 ? partial : mCommitted.text() + " " + partial);

        long fullEndAbs = mCommitted.base() + full.length();
        if (fullEndAbs < mDisplayedEndAbs) return;
        mDisplayedEndAbs = fullEndAbs;

        if (mMaxLines <= 0) {
            mSubtitleText.setText(full);
            return;
        }

        int from = CaptionWindow.clamp(mWindowStartAbs - mCommitted.base(), full.length());
        int rel = CaptionWindow.skipSpaces(full, from);
        String visible = full.substring(rel);

        int cut = overflowCut(visible);
        if (cut > 0) {
            visible = visible.substring(cut);
            mWindowStartAbs = mCommitted.base() + rel + cut;
        }
        mSubtitleText.setText(visible);
    }

    private int overflowCut(String visible) {
        int width = mSubtitleText.getWidth()
                - mSubtitleText.getPaddingLeft() - mSubtitleText.getPaddingRight();
        if (width <= 0 || visible.isEmpty()) return 0;
        StaticLayout layout = StaticLayout.Builder
                .obtain(visible, 0, visible.length(), mSubtitleText.getPaint(), width)
                .build();
        int lineCount = layout.getLineCount();
        return lineCount > mMaxLines ? layout.getLineStart(lineCount - mMaxLines) : 0;
    }

    private void createNotificationChannel() {
        Notifications.ensureChannel(this, CHANNEL_ID, R.string.section_subs, 0);
    }

    private Notification createNotification() {
        createNotificationChannel();

        Intent stopIntent = new Intent(this, LiveSubtitleService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.subs_notification_active))
                .setContentText(getString(R.string.subs_notification_recording))
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .addAction(new Notification.Action.Builder(null,
                        getString(R.string.subs_notification_stop), stopPendingIntent).build())
                .build();
    }

    @Override
    public void onDestroy() {
        stopSubtitleSession();
        super.onDestroy();
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        Log.w(TAG, "Foreground service timeout triggered (type=" + fgsType + ", startId=" + startId + ")");
        stopSubtitleSession();
        stopSelf(startId);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private native void initNative(LiveSubtitleService service);
    private native void cleanupNative();
    private native void pushAudio(float[] data, int length);
}
