package dev.notune.transcribe;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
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
import android.text.StaticLayout;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.content.IntentCompat;

import java.util.ArrayDeque;

public class LiveSubtitleService extends Service {
    private static final String TAG = "LiveSubtitleService";
    public static final String ACTION_START = "dev.notune.transcribe.START_SUBTITLES";
    public static final String ACTION_STOP = "dev.notune.transcribe.STOP_SUBTITLES";
    private static final String CHANNEL_ID = "LiveSubtitlesChannel";
    private static final int NOTIFICATION_ID = 12345;

    static {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                Log.e(TAG, "Failed to load native libraries", t);
            } catch (Throwable ignored) {}
        }
    }

    private MediaProjectionManager mProjectionManager;
    private MediaProjection mMediaProjection;
    private AudioRecord mAudioRecord;
    private Thread mAudioThread;
    private volatile boolean isRecording = false;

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

            try {
                Notification notification = createNotification();
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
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
        if (isRecording) return;

        initNative(this);
        setupOverlay();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startAudioCapture();
        } else {
            Log.e(TAG, "Live subtitles require Android 10 (API 29)+");
            stopSubtitleSession();
            stopSelf();
        }
    }

    private void stopSubtitleSession() {
        isRecording = false;
        AudioRecord record;
        Thread thread;
        synchronized (mAudioLock) {
            record = mAudioRecord;
            thread = mAudioThread;
        }
        if (record != null) {
            try {
                if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop();
                }
            } catch (Exception ignored) {
            }
        }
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
                if (mAudioThread == thread) {
                    mAudioThread = null;
                }
                if (mAudioRecord == record) {
                    mAudioRecord = null;
                    toRelease = record;
                }
            }
            releaseRecord(toRelease);
        }
        if (mMediaProjection != null) {
            try {
                mMediaProjection.stop();
            } catch (Exception ignored) {
            }
            mMediaProjection = null;
        }

        mTranslationGeneration++;
        mUtteranceGeneration++;
        mTranslationQueue.clear();
        mCaptionSegments.clear();
        mTranslationBusy = false;
        mLastPartial = "";
        mLastTranslatedPartial = "";
        mLastPartialSource = "";
        mPendingPartialSource = null;
        mPartialBusy = false;
        mTranslationFallbackToOriginal = false;
        if (mSubtitleContextWindow != null) mSubtitleContextWindow.clearCache();
        if (mDisplayStabilizer != null) {
            mDisplayStabilizer.resetUtterance();
            mDisplayStabilizer.resetWindow();
        }
        mTranslatedWindowStart = 0;
        mTranslationUnavailableNotified = false;
        mSubtitleSourceLanguage = SubtitleTranslationTargets.AUTO;
        mSessionResolvedSourceCode = null;
        if (mTranslator != null) {
            mTranslator.cancelAll();
            mTranslator = null;
        }
        removeOverlay();
        cleanupNative();
    }

    private static void releaseRecord(AudioRecord record) {
        if (record == null) {
            return;
        }
        try {
            if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop();
            }
        } catch (Exception ignored) {
        }
        try {
            record.release();
        } catch (Exception ignored) {
        }
    }

    private void setupOverlay() {
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        LayoutInflater inflater = LayoutInflater.from(this);

        mOverlayView = inflater.inflate(R.layout.service_subtitle, null);

        mMaxLines = SubtitlePrefs.getMaxLines(this);
        mSubtitleText = mOverlayView.findViewById(R.id.subs_text);
        mSubtitleText.setText(getString(R.string.subs_waiting_for_audio));

        mCommittedText.setLength(0);
        mCommittedBase = 0;
        mWindowStartAbs = 0;
        mDisplayedEndAbs = 0;

        mTranslationTarget = SubtitlePrefs.getTranslationTarget(this);
        mModelLanguage = MarkerFileHelper.readString(this, "model_language", "auto");
        mSubtitleSourceLanguage = SubtitlePrefs.getSourceLanguage(this);
        mSessionResolvedSourceCode = null;
        mSubtitleContextWindow = new SubtitleContextWindow();
        mDisplayStabilizer = new SubtitleDisplayStabilizer();
        mTranslatedWindowStart = 0;
        mLastTranslatedPartial = "";
        mLastPartialSource = "";
        mLastPartialTranslateTimeMs = 0L;
        mPendingPartialSource = null;
        mPartialBusy = false;
        mTranslationFallbackToOriginal = false;
        mTranslationMode = !SubtitleTranslationTargets.AUTO.equals(mTranslationTarget);
        mTranslator = mTranslationMode ? new OnDeviceSubtitleTranslator() : null;
        mTranslationGeneration++;
        mUtteranceGeneration++;
        mTranslationQueue.clear();
        mCaptionSegments.clear();
        mTranslationBusy = false;
        mLastPartial = "";
        mTranslationUnavailableNotified = false;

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
            return;
        }
        makeOverlayDraggable(params);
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
    @SuppressLint("MissingPermission")
    private void startAudioCapture() {
        Log.d(TAG, "Starting audio capture. MediaProjection: " + mMediaProjection);
        if (mMediaProjection == null) {
            Log.e(TAG, "MediaProjection is null, cannot capture audio");
            stopSubtitleSession();
            stopSelf();
            return;
        }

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

        try {
            final AudioRecord record = new AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferSize)
                    .setAudioPlaybackCaptureConfig(config)
                    .build();

            synchronized (mAudioLock) {
                mAudioRecord = record;
            }

            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize");
                stopSubtitleSession();
                stopSelf();
                return;
            }

            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to start recording. State: " + record.getRecordingState());
                stopSubtitleSession();
                stopSelf();
                return;
            }

            Log.d(TAG, "AudioRecord started successfully");

            final Thread audioThread = new Thread(this::audioLoop);
            synchronized (mAudioLock) {
                mAudioThread = audioThread;
                isRecording = true;
            }
            audioThread.start();
        } catch (Exception e) {
            Log.e(TAG, "Error starting AudioRecord", e);
            stopSubtitleSession();
            stopSelf();
        }
    }

    private void audioLoop() {
        Log.d(TAG, "Starting audio loop");
        final int bufferSize = 1024;
        final short[] buffer = new short[bufferSize];
        final float[] floatBuffer = new float[bufferSize];
        int totalRead = 0;
        final AudioRecord record;
        synchronized (mAudioLock) {
            record = mAudioRecord;
        }
        if (record == null) {
            Log.e(TAG, "Audio loop started without an AudioRecord");
            return;
        }

        try {
            while (isRecording) {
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
                if (mAudioRecord == record) {
                    mAudioRecord = null;
                }
                if (mAudioThread == Thread.currentThread()) {
                    mAudioThread = null;
                    isRecording = false;
                }
            }
            Log.d(TAG, "Audio loop finished");
        }
    }

    private final StringBuilder mCommittedText = new StringBuilder();
    private static final int MAX_COMMITTED_CHARS = 600;
    private long mCommittedBase = 0;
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
    private int mTranslatedWindowStart = 0;
    private String mLastTranslatedPartial = "";
    private String mLastPartialSource = "";
    private long mLastPartialTranslateTimeMs = 0L;
    private String mPendingPartialSource = null;
    private boolean mPartialBusy = false;
    private boolean mTranslationFallbackToOriginal = false;
    private static final long PARTIAL_TRANSLATE_DEBOUNCE_MS = 380L;
    private final ArrayDeque<CaptionSegment> mCaptionSegments = new ArrayDeque<>();
    private final ArrayDeque<TranslationJob> mTranslationQueue = new ArrayDeque<>();
    private boolean mTranslationBusy = false;
    private int mTranslationGeneration = 0;
    private int mUtteranceGeneration = 0;
    private String mLastPartial = "";
    private boolean mTranslationUnavailableNotified = false;
    private static final int MAX_CAPTION_SEGMENTS = 24;
    private static final int MAX_TRANSLATION_QUEUE = 8;

    private static final class CaptionSegment {
        String shown;
        boolean finalText;
        CaptionSegment(String shown) {
            this.shown = shown;
        }
    }

    private static final class TranslationJob {
        final String text;
        final int generation;
        TranslationJob(String text, int generation) {
            this.text = text;
            this.generation = generation;
        }
    }

    public void onStatusUpdate(String status) {
        mMainHandler.post(() -> {
            if (mSubtitleText == null || status == null || status.isEmpty()) return;
            if (status.startsWith("Error")) {
                mSubtitleText.setText(status);
            }
        });
    }

    public void onSubtitleText(String text, boolean isFinal) {
        mMainHandler.post(() -> {
            if (mSubtitleText == null) return;
            if (isFinal) {
                if (text.isEmpty()) return;

                if (mTranslationMode) {
                    mLastPartial = "";
                    onFinalTranslated(text);
                } else {
                    if (mCommittedText.length() > 0) mCommittedText.append(' ');
                    mCommittedText.append(text);
                    int excess = mCommittedText.length() - MAX_COMMITTED_CHARS;
                    if (excess > 0) {
                        mCommittedText.delete(0, excess);
                        mCommittedBase += excess;
                    }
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
        if (mTranslationFallbackToOriginal) {
            mLastPartialSource = "";
            mLastTranslatedPartial = "";
            mPendingPartialSource = null;
            addFinalSegment(text, true);
            if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
            resolveSource(text);
            mSubtitleContextWindow.recordFinal(text, text,
                    mSessionResolvedSourceCode, System.currentTimeMillis());
            renderTranslatedCaption("");
            return;
        }
        if (isPunctuationOnly(text) || mTranslationQueue.size() >= MAX_TRANSLATION_QUEUE) {
            mLastPartialSource = "";
            mLastTranslatedPartial = "";
            mPendingPartialSource = null;
            addFinalSegment(text, true);
            if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
            resolveSource(text);
            mSubtitleContextWindow.recordFinal(text, text,
                    mSessionResolvedSourceCode, System.currentTimeMillis());
            renderTranslatedCaption("");
            return;
        }
        long now = System.currentTimeMillis();
        resolveSource(text);
        String sourceCode = mSessionResolvedSourceCode;
        String targetCode = SubtitleTranslationTargets.mlKitCode(mTranslationTarget);

        String contextPrefix = mSubtitleContextWindow.effectiveContextPrefix(sourceCode, now);
        String cached = mSubtitleContextWindow.getCached(sourceCode, targetCode,
                contextPrefix, text);

        if (mTranslationQueue.isEmpty() && !mTranslationBusy
                && (cached != null || (mLastPartialSource.equals(text)
                        && !mLastTranslatedPartial.isEmpty()))) {
            String translated = (cached != null) ? cached : mLastTranslatedPartial;
            mLastPartialSource = "";
            mLastTranslatedPartial = "";
            mPendingPartialSource = null;
            mSubtitleContextWindow.recordFinal(text, translated, sourceCode, now);
            addFinalSegment(translated, true);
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

    private void onPartialTranslated(String text) {
        if (text == null || text.trim().isEmpty()) return;
        if (mTranslationFallbackToOriginal) {
            mLastTranslatedPartial = text;
            return;
        }
        if (!hasMeaningfulGrowth(text, mLastPartialSource)) {
            return;
        }
        long now = System.currentTimeMillis();
        resolveSource(text);
        String sourceCode = mSessionResolvedSourceCode;
        String targetCode = SubtitleTranslationTargets.mlKitCode(mTranslationTarget);
        String contextPrefix = mSubtitleContextWindow.effectiveContextPrefix(sourceCode, now);
        String cached = mSubtitleContextWindow.getCached(sourceCode, targetCode,
                contextPrefix, text);
        if (cached != null) {
            mLastTranslatedPartial = (mDisplayStabilizer != null)
                    ? mDisplayStabilizer.stabilize(cached)
                    : cached;
            mLastPartialSource = text;
            return;
        }
        if (mPartialBusy) {
            mPendingPartialSource = text;
            return;
        }
        if (now - mLastPartialTranslateTimeMs < PARTIAL_TRANSLATE_DEBOUNCE_MS) {
            mPendingPartialSource = text;
            final String pending = text;
            final int gen = mTranslationGeneration;
            mMainHandler.postDelayed(() -> {
                if (gen != mTranslationGeneration || mSubtitleText == null) return;
                if (mPendingPartialSource == pending) {
                    mPendingPartialSource = null;
                    onPartialTranslated(pending);

                    renderTranslatedCaption("");
                }
            }, PARTIAL_TRANSLATE_DEBOUNCE_MS - (now - mLastPartialTranslateTimeMs));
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
        final int gen = mTranslationGeneration;
        final int uttGen = mUtteranceGeneration;

        final String payload = (mSubtitleContextWindow != null)
                ? mSubtitleContextWindow.buildPayload(text, sourceCode, now)
                : text;
        mTranslator.translate(payload, sourceCode, targetCode, new SubtitleTranslator.Callback() {
            @Override
            public void onSuccess(String translated) {
                mMainHandler.post(() -> {
                    if (gen != mTranslationGeneration) return;
                    mPartialBusy = false;
                    if (uttGen != mUtteranceGeneration) {
                        String pending = mPendingPartialSource;
                        mPendingPartialSource = null;
                        if (pending != null) onPartialTranslated(pending);
                        return;
                    }
                    String extracted = (mSubtitleContextWindow != null)
                            ? mSubtitleContextWindow.extractTranslated(translated)
                            : (translated == null ? "" : translated.trim());
                    if (mSubtitleContextWindow != null) {
                        mSubtitleContextWindow.putCached(sourceCode, targetCode,
                                contextPrefix, text, extracted);
                    }
                    if (mDisplayStabilizer != null) {
                        mLastTranslatedPartial = mDisplayStabilizer.stabilize(extracted);
                    } else {
                        mLastTranslatedPartial = extracted;
                    }
                    renderTranslatedCaption("");
                    String pending = mPendingPartialSource;
                    mPendingPartialSource = null;
                    if (pending != null) onPartialTranslated(pending);
                });
            }

            @Override
            public void onFailure(Throwable error) {
                mMainHandler.post(() -> {
                    if (gen != mTranslationGeneration) return;
                    mPartialBusy = false;
                    if (uttGen == mUtteranceGeneration) {
                        mLastTranslatedPartial = text;

                        renderTranslatedCaption("");
                    }
                    String pending = mPendingPartialSource;
                    mPendingPartialSource = null;
                    if (pending != null) onPartialTranslated(pending);
                });
            }

            @Override
            public void onUnavailable() {
                mMainHandler.post(() -> {
                    if (gen != mTranslationGeneration) return;
                    if (mTranslationUnavailableNotified) return;
                    mTranslationUnavailableNotified = true;
                    mTranslationFallbackToOriginal = true;
                    Toast.makeText(LiveSubtitleService.this,
                            R.string.subs_translation_unavailable, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void resolveSource(String text) {
        String sc = SourceLanguageResolver.resolve(text, mSubtitleSourceLanguage,
                mModelLanguage, mSessionResolvedSourceCode);
        if (sc != null) mSessionResolvedSourceCode = sc;
    }

    private void addFinalSegment(String shown, boolean finalText) {
        CaptionSegment segment = new CaptionSegment(shown);
        segment.finalText = finalText;
        mCaptionSegments.addLast(segment);
        trimCaptionSegments();
    }

    private static boolean hasMeaningfulGrowth(String current, String previous) {
        if (previous == null || previous.trim().isEmpty()) return true;
        if (current == null || current.trim().isEmpty()) return false;
        if (endsWithPunctuation(current) && !endsWithPunctuation(previous)) return true;
        int cjkGrowth = countCjk(current) - countCjk(previous);
        if (cjkGrowth >= 2) return true;
        int prevWords = previous.trim().split("\\s+").length;
        int curWords = current.trim().split("\\s+").length;
        if (curWords > prevWords) return true;
        return false;
    }

    private static int countCjk(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) n++;
            else if (c >= 0x3040 && c <= 0x30FF) n++;
            else if (c >= 0xAC00 && c <= 0xD7AF) n++;
        }
        return n;
    }

    private static boolean endsWithPunctuation(String s) {
        if (s == null) return false;
        String trimmed = s.trim();
        if (trimmed.isEmpty()) return false;
        char c = trimmed.charAt(trimmed.length() - 1);
        return c == ',' || c == '.' || c == '!' || c == '?' || c == ';'
                || c == '，' || c == '。' || c == '！' || c == '？'
                || c == '、' || c == '；' || c == '：';
    }

    private void enqueueTranslation(String text) {
        mTranslationQueue.addLast(new TranslationJob(text, mTranslationGeneration));
        pumpTranslationQueue();
    }

    private void pumpTranslationQueue() {
        if (mTranslationBusy || mTranslationQueue.isEmpty() || mTranslator == null) return;
        mTranslationBusy = true;
        final TranslationJob job = mTranslationQueue.peek();
        final String sourceCode = SourceLanguageResolver.resolve(
                job.text, mSubtitleSourceLanguage, mModelLanguage, mSessionResolvedSourceCode);
        if (sourceCode != null) {
            mSessionResolvedSourceCode = sourceCode;
        }
        final String targetCode = SubtitleTranslationTargets.mlKitCode(mTranslationTarget);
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
                    if (job.generation != mTranslationGeneration) {
                        applyTranslation(job, "");
                        return;
                    }
                    String extracted = (mSubtitleContextWindow != null)
                            ? mSubtitleContextWindow.extractTranslated(translated)
                            : (translated == null ? "" : translated.trim());
                    if (mSubtitleContextWindow != null) {
                        mSubtitleContextWindow.putCached(sourceCode, targetCode,
                                contextPrefix, job.text, extracted);
                    }
                    applyTranslation(job, extracted);
                });
            }

            @Override
            public void onFailure(Throwable error) {
                mMainHandler.post(() -> applyTranslation(job, job.text));
            }

            @Override
            public void onUnavailable() {
                mMainHandler.post(() -> {
                    if (job.generation != mTranslationGeneration) return;
                    mTranslationFallbackToOriginal = true;
                    if (mTranslationUnavailableNotified) return;
                    mTranslationUnavailableNotified = true;
                    Toast.makeText(LiveSubtitleService.this,
                            R.string.subs_translation_unavailable, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void applyTranslation(TranslationJob job, String translated) {
        mTranslationBusy = false;
        mTranslationQueue.remove(job);
        if (job.generation != mTranslationGeneration) {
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
        addFinalSegment(translated, true);
        if (mDisplayStabilizer != null) mDisplayStabilizer.resetUtterance();
        renderTranslatedCaption("");
        pumpTranslationQueue();
    }

    private void renderTranslatedCaption(String partial) {
        if (mSubtitleText == null) return;
        StringBuilder full = new StringBuilder();
        for (CaptionSegment s : mCaptionSegments) {
            full.append(s.shown);
            full.append(' ');
        }
        String tail = partial.isEmpty() ? mLastTranslatedPartial : partial;
        boolean hasTail = !tail.isEmpty();
        int tailStart = full.length();
        if (hasTail) full.append(tail);
        String text = full.toString();
        if (text.isEmpty()) {
            mSubtitleText.setText("");
            return;
        }

        if (mTranslatedWindowStart > text.length()) mTranslatedWindowStart = text.length();

        while (mTranslatedWindowStart < text.length() && text.charAt(mTranslatedWindowStart) == ' ') {
            mTranslatedWindowStart++;
        }
        String visible = text.substring(Math.min(mTranslatedWindowStart, text.length()));
        int tailVisibleStart = tailStart - mTranslatedWindowStart;
        if (tailVisibleStart < 0) tailVisibleStart = -1;

        if (mMaxLines > 0) {
            int width = mSubtitleText.getWidth()
                    - mSubtitleText.getPaddingLeft() - mSubtitleText.getPaddingRight();
            if (width > 0 && !visible.isEmpty()) {
                StaticLayout layout = StaticLayout.Builder
                        .obtain(visible, 0, visible.length(), mSubtitleText.getPaint(), width)
                        .build();
                int lineCount = layout.getLineCount();
                if (lineCount > mMaxLines) {
                    int cut = layout.getLineStart(lineCount - mMaxLines);
                    if (cut > 0) {
                        mTranslatedWindowStart += cut;
                        if (mTranslatedWindowStart > text.length()) mTranslatedWindowStart = text.length();
                        visible = text.substring(mTranslatedWindowStart);
                        tailVisibleStart = tailStart - mTranslatedWindowStart;
                        if (tailVisibleStart < 0) tailVisibleStart = -1;
                    }
                }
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

    private void trimCaptionSegments() {
        while (mCaptionSegments.size() > MAX_CAPTION_SEGMENTS) {
            CaptionSegment first = mCaptionSegments.peekFirst();
            if (first != null && !first.finalText) break;
            CaptionSegment removed = mCaptionSegments.removeFirst();
            if (removed != null && removed.shown != null) {
                int dropped = removed.shown.length() + 1;
                mTranslatedWindowStart = Math.max(0, mTranslatedWindowStart - dropped);
            }
        }
    }

    private static boolean isPunctuationOnly(String text) {
        String t = text.trim();
        if (t.isEmpty()) return true;
        for (int i = 0; i < t.length(); i++) {
            if (Character.isLetterOrDigit(t.charAt(i))) return false;
        }
        return true;
    }

    private void updateDisplay(String partial) {
        String full = partial.isEmpty()
                ? mCommittedText.toString()
                : (mCommittedText.length() == 0 ? partial : mCommittedText + " " + partial);

        long fullEndAbs = mCommittedBase + full.length();
        if (fullEndAbs < mDisplayedEndAbs) return;
        mDisplayedEndAbs = fullEndAbs;

        if (mMaxLines <= 0) {
            mSubtitleText.setText(full);
            return;
        }

        int rel = (int) Math.max(0, Math.min(mWindowStartAbs - mCommittedBase, full.length()));

        while (rel < full.length() && full.charAt(rel) == ' ') rel++;
        String visible = full.substring(rel);

        int width = mSubtitleText.getWidth()
                - mSubtitleText.getPaddingLeft() - mSubtitleText.getPaddingRight();
        if (width > 0 && !visible.isEmpty()) {
            StaticLayout layout = StaticLayout.Builder
                    .obtain(visible, 0, visible.length(), mSubtitleText.getPaint(), width)
                    .build();
            int lineCount = layout.getLineCount();
            if (lineCount > mMaxLines) {
                int cut = layout.getLineStart(lineCount - mMaxLines);
                visible = visible.substring(cut);
                mWindowStartAbs = mCommittedBase + rel + cut;
            }
        }
        mSubtitleText.setText(visible);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.section_subs), NotificationManager.IMPORTANCE_LOW);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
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
