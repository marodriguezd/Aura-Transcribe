package com.marodriguezd.auratranscribe

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.core.content.IntentCompat
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleCaptionState
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleComposeHost
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Live subtitles: captures the device's playback audio under a
 * MediaProjection consent, feeds it to the on-device engine and
 * paints the recognised (optionally translated) captions in an
 * overlay window. The session contract is AGENTS.md §11.2; the
 * caption surface is the Compose host in `ui/subtitles/`, driven
 * through [SubtitleCaptionAdapter] — the service computes every
 * display decision and pushes immutable snapshots, exactly as it
 * computed them before calling `setText` on the retired layout.
 */
class LiveSubtitleService : Service() {

    private var mProjectionManager: MediaProjectionManager? = null
    private var mMediaProjection: MediaProjection? = null
    private var mAudioRecord: AudioRecord? = null
    private var mAudioThread: Thread? = null

    @Volatile
    private var isRecording = false

    /** Session generation of the audio loop; bumped on every stop. */
    @Volatile
    private var mAudioGeneration = 0

    /**
     * True while a subtitle session exists, live or with its capture loop
     * already dead: set at session start and cleared by the one effective
     * stop. Guards the session start against stacking a second window and
     * translator on a live or zombie session, and makes the stop
     * idempotent (one native cleanup per session).
     */
    @Volatile
    private var mSessionActive = false

    /**
     * Generation of the current subtitle session for the native
     * callbacks; bumped on every start and every effective stop, so a
     * callback enqueued by a dead session is dropped after a restart.
     */
    @Volatile
    private var mSessionGeneration = 0

    private val mAudioLock = Any()
    private var mWindowManager: WindowManager? = null
    private var mOverlayHost: SubtitleComposeHost? = null
    private var mCaptionMeasurer: SubtitleCaptionAdapter.CaptionCutMeasurer? = null

    /** The caption text's real laid-out width in px, fed by the
     * composition's `onSizeChanged`; 0 until the first frame reports. */
    private var mCaptionTextWidthPx = 0
    private lateinit var mMainHandler: Handler

    override fun onCreate() {
        super.onCreate()
        mMainHandler = Handler(Looper.getMainLooper())
        mProjectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY

        if (ACTION_START == intent.action) {
            val code = intent.getIntExtra("code", 0)
            val data = IntentCompat.getParcelableExtra(intent, "data", Intent::class.java)

            if (code == 0 || data == null) {
                Log.e(TAG, "Missing or invalid extras for media projection")
                stopSelf()
                return START_NOT_STICKY
            }

            // Android 14+ requires the mediaProjection foreground service to be
            // running before the projection is obtained from the consent token.
            try {
                val notification = createNotification()
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(
                        NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start foreground service", e)
                stopSelf()
                return START_NOT_STICKY
            }

            if (!obtainMediaProjection(code, data)) {
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Could not stop the foreground service", e)
                }
                releaseProjection()
                stopSelf()
                return START_NOT_STICKY
            }

            startSubtitleSession()
        } else if (ACTION_STOP == intent.action) {
            stopSubtitleSession()
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun obtainMediaProjection(code: Int, data: Intent): Boolean {
        if (mMediaProjection != null) return true
        val projection: MediaProjection? = try {
            mProjectionManager?.getMediaProjection(code, data)
        } catch (e: SecurityException) {
            Log.e(TAG, "MediaProjection consent rejected", e)
            return false
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not obtain MediaProjection", e)
            return false
        }
        if (projection == null) {
            Log.e(TAG, "MediaProjection was null")
            return false
        }
        mMediaProjection = projection

        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    mMainHandler.post {
                        stopSubtitleSession()
                        stopSelf()
                    }
                }
            },
            mMainHandler,
        )
        return true
    }

    private fun releaseProjection() {
        val projection = mMediaProjection
        if (projection != null) {
            try {
                projection.stop()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not stop MediaProjection", e)
            }
            mMediaProjection = null
        }
    }

    private fun startSubtitleSession() {
        if (mSessionActive) return
        mSessionActive = true
        mSessionGeneration++

        initNative(this)
        if (!setupOverlay()) {
            // Without the overlay there is no on-screen close button:
            // never capture audio the user cannot see running.
            Log.e(TAG, "Subtitle overlay could not be attached; not starting capture")
            stopSubtitleSession()
            stopSelf()
            return
        }

        mSrtLog.clear()
        mSrtSessionStartMs = SystemClock.elapsedRealtime()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startAudioCapture()
        } else {
            Log.e(TAG, "Live subtitles require Android 10 (API 29)+")
            stopSubtitleSession()
            stopSelf()
        }
    }

    private fun stopSubtitleSession() {
        // Idempotent: releasing the projection fires its own onStop,
        // which posts a second stop, and onDestroy stops again. Only the
        // first call per session tears anything down, so the native
        // cleanup runs exactly once per session; the projection's own
        // onStop still lands here while the session is active and does
        // dismantle it.
        if (!mSessionActive) return
        mSessionActive = false
        mSessionGeneration++
        // Session stop: cues still inside their presentation delay belong
        // to the session record even though they will never be shown —
        // flush them into the SRT log in close order before it renders.
        for (text in mHoldPolicy.dueCues(Long.MAX_VALUE)) {
            logFinalizedCue(text)
        }
        flushSrtSession()
        isRecording = false
        stopAudioCapture()
        resetTranslationState()
        mMainHandler.removeCallbacks(mHoldDrainRunnable)
        mHoldPolicy.clear()
        mSubtitleSourceLanguage = SubtitleTranslationTargets.AUTO
        mSessionResolvedSourceCode = null
        val translator = mTranslator
        if (translator != null) {
            translator.cancelAll()
            mTranslator = null
        }
        removeOverlay()
        cleanupNative()
    }

    /** Records one finalized caption in the session's SRT log (main thread). */
    private fun logFinalizedCue(text: String?) {
        val start = mSrtSessionStartMs
        if (start == 0L || text == null) return
        mSrtLog.add(SystemClock.elapsedRealtime() - start, text)
    }

    /**
     * Renders the finished session's SRT log to the store file the subtitle
     * screen offers to save. Runs on session stop; a no-op when the session
     * produced no finalized captions (including the start-failure paths that
     * also pass through stopSubtitleSession). The write itself is handed to
     * a short-lived thread so stopping never blocks on disk.
     */
    private fun flushSrtSession() {
        val start = mSrtSessionStartMs
        mSrtSessionStartMs = 0
        if (start == 0L || mSrtLog.isEmpty()) {
            mSrtLog.clear()
            return
        }
        val endMs = SystemClock.elapsedRealtime() - start
        val srt = SrtFormatter.format(mSrtLog.buildCues(endMs))
        mSrtLog.clear()
        if (srt.isEmpty()) return
        val target = SubtitleSrtStore.file(this)
        // One lane for every session's write (B2): two sessions
        // ending back to back used to race two truncating writers
        // on the same file, and the older session could win. On a
        // single-thread executor the writes land in call order, so
        // the newest session's file is the one that stays.
        SRT_SAVE_EXECUTOR.execute {
            try {
                val out: OutputStream = FileOutputStream(target, false)
                out.use { it.write(srt.toByteArray(StandardCharsets.UTF_8)) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not store the session subtitles", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not store the session subtitles", e)
            }
        }
    }

    private fun stopAudioCapture() {
        // Invalidate the running loop's generation first: a thread
        // still blocked in read() when a new session starts must exit
        // instead of pushing the old session's audio into the new one.
        synchronized(mAudioLock) {
            mAudioGeneration = SubtitleAudioLoop.nextGeneration(mAudioGeneration)
        }
        val record: AudioRecord?
        val thread: Thread?
        synchronized(mAudioLock) {
            record = mAudioRecord
            thread = mAudioThread
        }
        stopQuietly(record)
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(500)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (SubtitleAudioLoop.mayReleaseRecord(thread)) {
            var toRelease: AudioRecord? = null
            synchronized(mAudioLock) {
                if (mAudioThread == thread) mAudioThread = null
                if (mAudioRecord == record) {
                    mAudioRecord = null
                    toRelease = record
                }
            }
            releaseRecord(toRelease)
        }
        releaseProjection()
    }

    /** Clears every in-flight translation and the text built from it. */
    private fun resetTranslationState() {
        mTranslationQueue.reset()
        mUtteranceGeneration++
        mCaptionBuffer.clear()
        mLastPartial = ""
        mLastTranslatedPartial = ""
        mLastPartialSource = ""
        mPendingPartialSource = null
        mPartialBusy = false
        mTranslationFallbackToOriginal = false
        mTranslationUnavailableNotified = false
        mSubtitleContextWindow?.clearCache()
        val stabilizer = mDisplayStabilizer
        if (stabilizer != null) {
            stabilizer.resetUtterance()
            stabilizer.resetWindow()
        }
    }

    /** @return false when the overlay window could not be attached. */
    private fun setupOverlay(): Boolean {
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        mWindowManager = windowManager

        mMaxLines = SubtitlePrefs.getMaxLines(this)
        mHoldPolicy = SubtitleHoldPolicy(
            SubtitlePrefs.delayMs(SubtitlePrefs.getDelayMode(this)),
        )
        mCaptionTextWidthPx = 0
        mCaptionMeasurer = SubtitleCaptionAdapter.StaticLayoutCaptionMeasurer(
            SubtitleCaptionAdapter.captionPaint(this),
        ) { mCaptionTextWidthPx }

        val host = SubtitleCaptionAdapter.createHost(
            this,
            onClose = {
                val stopIntent = Intent(this@LiveSubtitleService, LiveSubtitleService::class.java)
                stopIntent.action = ACTION_STOP
                startService(stopIntent)
            },
            onTextWidthChanged = { width -> mCaptionTextWidthPx = width },
        )
        // The strip wears the app's chosen theme, pushed before the
        // view is added — the bubble host's recipe (ThemePrefs
        // marker, never the host app's night mode underneath).
        val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
        host.darkTheme.value = ThemePrefs.isNight(night)
        host.captionState.value =
            SubtitleCaptionState(getString(R.string.subs_waiting_for_audio))

        mCommitted.clear()
        mWindowStartAbs = 0
        mDisplayedEndAbs = 0

        mTranslationTarget = SubtitlePrefs.getTranslationTarget(this)
        mModelLanguage =
            MarkerFileHelper.readString(this, MarkerStore.MODEL_LANGUAGE, "auto") ?: "auto"
        mSubtitleSourceLanguage = SubtitlePrefs.getSourceLanguage(this)
        mSessionResolvedSourceCode = null
        mSubtitleContextWindow = SubtitleContextWindow()
        mDisplayStabilizer = SubtitleDisplayStabilizer()
        mLastPartialTranslateTimeMs = 0L
        resetTranslationState()
        mTranslationMode = SubtitleTranslationTargets.AUTO != mTranslationTarget
        mTranslator = if (mTranslationMode) OnDeviceSubtitleTranslator() else null

        // The caption window carries no blur since wave 5: the
        // strip is opaque by design (§3.10), and the blur policy
        // that used to route this window retired with it.
        val params = SubtitleCaptionAdapter.windowParams(SubtitlePrefs.getOverlayY(this))

        try {
            windowManager.addView(host.view, params)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to attach subtitle overlay window", e)
            mCaptionMeasurer = null
            host.dispose()
            return false
        }
        mOverlayHost = host
        host.view.setOnTouchListener(
            SubtitleCaptionAdapter.dragListener(windowManager, params) { y ->
                SubtitlePrefs.setOverlayY(this, y)
            },
        )
        return true
    }

    private fun removeOverlay() {
        val host = mOverlayHost
        val windowManager = mWindowManager
        if (host != null && windowManager != null) {
            try {
                windowManager.removeView(host.view)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Failed to remove subtitle overlay window", e)
            }
            mOverlayHost = null
            host.dispose()
        }
        mCaptionMeasurer = null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    // MediaProjection captures internal audio only after explicit consent, with RECORD_AUDIO held.
    @SuppressLint("MissingPermission")
    private fun startAudioCapture() {
        Log.d(TAG, "Starting audio capture. MediaProjection: " + mMediaProjection)
        if (mMediaProjection == null) {
            Log.e(TAG, "MediaProjection is null, cannot capture audio")
            abandonCapture()
            return
        }
        try {
            val record = buildCaptureRecord()
            synchronized(mAudioLock) {
                mAudioRecord = record
            }
            if (!ensureRecordingStarted(record)) return
        } catch (e: Exception) {
            Log.e(TAG, "Error starting AudioRecord", e)
            abandonCapture()
            return
        }
        Log.d(TAG, "AudioRecord started successfully")
        startAudioThread()
    }

    // Playback capture is API 29+; startAudioCapture is only reached after the
    // projection setup has already required Q.
    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private fun buildCaptureRecord(): AudioRecord {
        val config = AudioPlaybackCaptureConfiguration.Builder(mMediaProjection!!)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        val bufferSize = maxOf(minBufferSize, 16000)
        val format = AudioFormat.Builder()
            .setEncoding(audioFormat)
            .setSampleRate(sampleRate)
            .setChannelMask(channelConfig)
            .build()
        return AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setAudioPlaybackCaptureConfig(config)
            .build()
    }

    private fun ensureRecordingStarted(record: AudioRecord): Boolean {
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialize")
            abandonCapture()
            return false
        }
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            Log.e(
                TAG, "AudioRecord failed to start recording. State: " +
                    record.recordingState,
            )
            abandonCapture()
            return false
        }
        return true
    }

    private fun startAudioThread() {
        val generation: Int
        synchronized(mAudioLock) {
            generation = mAudioGeneration
        }
        val audioThread = Thread { audioLoop(generation) }
        synchronized(mAudioLock) {
            mAudioThread = audioThread
            isRecording = true
        }
        audioThread.start()
    }

    private fun abandonCapture() {
        stopSubtitleSession()
        stopSelf()
    }

    private fun audioLoop(generation: Int) {
        Log.d(TAG, "Starting audio loop")
        val bufferSize = 1024
        val buffer = ShortArray(bufferSize)
        val floatBuffer = FloatArray(bufferSize)
        var totalRead = 0
        val record: AudioRecord?
        synchronized(mAudioLock) {
            record = mAudioRecord
        }

        try {
            if (record == null) {
                Log.e(TAG, "Audio loop started without an AudioRecord")
            }
            while (record != null &&
                SubtitleAudioLoop.shouldContinue(isRecording, generation, mAudioGeneration)
            ) {
                val read: Int
                try {
                    read = record.read(buffer, 0, bufferSize)
                } catch (t: Throwable) {
                    Log.w(TAG, "Audio read stopped", t)
                    break
                }
                if (read > 0) {
                    totalRead += read
                    if (BuildConfig.DEBUG && totalRead % (16000 * 5) < read) {
                        Log.d(TAG, "Reading audio... Total samples: $totalRead")
                    }

                    SubtitleAudioLoop.toNormalizedFloats(buffer, read, floatBuffer)
                    pushAudio(floatBuffer, read)
                } else if (read < 0) {
                    Log.e(TAG, "Audio read error: $read")
                    break
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Audio loop stopped", t)
        } finally {
            releaseRecord(record)
            synchronized(mAudioLock) {
                if (mAudioRecord == record) mAudioRecord = null
                if (mAudioThread == Thread.currentThread()) {
                    mAudioThread = null
                    isRecording = false
                }
            }
            Log.d(TAG, "Audio loop finished")
            onAudioLoopEnded()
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
    private fun onAudioLoopEnded() {
        mMainHandler.post {
            if (!mSessionActive || isRecording) return@post
            Log.w(TAG, "Audio loop ended without a session stop; tearing the session down")
            stopSubtitleSession()
            stopSelf()
        }
    }

    private val mCommitted = CommittedTranscript()
    private var mWindowStartAbs = 0L
    private var mMaxLines = SubtitlePrefs.DEFAULT_MAX_LINES
    private var mDisplayedEndAbs = 0L

    // The presentation hold of the no-translation regime (grill
    // S1/S4/S5): finals wait out the user's delay in the policy
    // before they enter mCommitted, and partials never paint.
    // Recreated per session in setupOverlay with the delay the
    // settings hold at session start. The translation regime does
    // not consult it yet — Pieza 2 puts it on the same policy.
    private var mHoldPolicy = SubtitleHoldPolicy(SubtitlePrefs.AUTO_DELAY_MS)
    private val mHoldDrainRunnable = Runnable { drainHoldPolicy() }
    private var mTranslationMode = false
    private var mTranslationTarget: String = SubtitleTranslationTargets.AUTO
    private var mModelLanguage = "auto"
    private var mSubtitleSourceLanguage: String = SubtitleTranslationTargets.AUTO
    private var mSessionResolvedSourceCode: String? = null
    private var mTranslator: SubtitleTranslator? = null
    private var mSubtitleContextWindow: SubtitleContextWindow? = null
    private var mDisplayStabilizer: SubtitleDisplayStabilizer? = null
    private var mLastTranslatedPartial = ""
    private var mLastPartialSource = ""
    private var mLastPartialTranslateTimeMs = 0L
    private var mPendingPartialSource: String? = null
    private var mPartialBusy = false
    private var mTranslationFallbackToOriginal = false
    private val mCaptionBuffer = CaptionSegmentBuffer()

    // SRT export of the session: finalized captions only, logged with their
    // offset from the session start (the native callback carries no
    // timestamps). Display state is never derived from this log.
    private val mSrtLog = SubtitleCueLog()

    @Volatile
    private var mSrtSessionStartMs = 0L
    private val mTranslationQueue = SubtitleTranslationQueue()
    private var mUtteranceGeneration = 0
    private var mLastPartial = ""
    private var mTranslationUnavailableNotified = false

    /**
     * Mirrors FloatingOverlayService.postForSession: the body is
     * dropped unless the session generation captured at callback time is
     * still the current one when it runs, so a final or partial enqueued
     * just before a stop cannot land on a quickly restarted session.
     */
    private fun postForSession(sessionGeneration: Int, body: () -> Unit) {
        if (sessionGeneration != mSessionGeneration) return
        mMainHandler.post {
            if (sessionGeneration != mSessionGeneration) return@post
            body()
        }
    }

    fun onStatusUpdate(status: String?) {
        val gen = mSessionGeneration
        postForSession(gen) {
            if (mOverlayHost == null || status.isNullOrEmpty()) return@postForSession
            if (status.startsWith("Error")) {
                // The raw engine error is free-form English: the caption
                // view shows the localised problem line and the raw text
                // goes to the log.
                Log.w(TAG, "Engine reported a subtitle problem: $status")
                pushCaption(SubtitleCaptionState(getString(R.string.subs_status_problem)))
            }
        }
    }

    fun onSubtitleText(text: String, isFinal: Boolean) {
        val gen = mSessionGeneration
        postForSession(gen) {
            if (mOverlayHost == null) return@postForSession
            if (isFinal) {
                if (text.isEmpty()) return@postForSession

                if (mTranslationMode) {
                    mLastPartial = ""
                    onFinalTranslated(text)
                } else {
                    // The hold (S1/S5): the closed sentence waits
                    // out its delay in the policy and enters the
                    // committed window only when the drain publishes
                    // it — never live, never word by word.
                    mHoldPolicy.onFinal(text, SystemClock.elapsedRealtime())
                    scheduleHoldDrain()
                }
            } else {
                if (mTranslationMode) {
                    mLastPartial = text
                    onPartialTranslated(text)
                    renderTranslatedCaption("")
                } else {
                    // Partials never paint in this regime (S1): the
                    // policy takes them and discards them by design.
                    mHoldPolicy.onPartial(text, SystemClock.elapsedRealtime())
                }
            }
        }
    }

    /**
     * Arms the hold drain for the head cue's wake instant. Called
     * whenever a final enters the hold and after every drain; at
     * most one drain is ever armed.
     */
    private fun scheduleHoldDrain() {
        mMainHandler.removeCallbacks(mHoldDrainRunnable)
        if (!mSessionActive) return
        val wake = mHoldPolicy.nextWakeAtMs() ?: return
        val delay = wake - SystemClock.elapsedRealtime()
        mMainHandler.postDelayed(mHoldDrainRunnable, if (delay > 0) delay else 0)
    }

    /**
     * Publishes every cue the hold releases: each enters the
     * committed window whole and is logged for the session SRT at
     * its publication instant — the commit the record has always
     * timestamped, now the moment the caption actually lands.
     */
    private fun drainHoldPolicy() {
        if (!mSessionActive || mOverlayHost == null) return
        val published = mHoldPolicy.dueCues(SystemClock.elapsedRealtime())
        for (text in published) {
            mCommitted.append(text)
            logFinalizedCue(text)
        }
        if (published.isNotEmpty()) updateDisplay("")
        scheduleHoldDrain()
    }

    private fun onFinalTranslated(text: String) {
        if (text.trim().isEmpty()) return
        mUtteranceGeneration++
        if (mTranslationFallbackToOriginal ||
            SubtitleTextMetrics.isPunctuationOnly(text) ||
            !mTranslationQueue.canEnqueue()
        ) {
            commitUntranslated(text)
            return
        }
        val now = System.currentTimeMillis()
        resolveSource(text)
        val sourceCode = mSessionResolvedSourceCode
        val targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget)

        val contextPrefix = mSubtitleContextWindow!!.effectiveContextPrefix(sourceCode, now)
        val cached = mSubtitleContextWindow!!.getCached(sourceCode, targetCode, contextPrefix, text)

        if (mTranslationQueue.isEmpty() && !mTranslationQueue.isBusy() &&
            (cached != null || (mLastPartialSource == text && mLastTranslatedPartial.isNotEmpty()))
        ) {
            val translated = cached ?: mLastTranslatedPartial
            mLastPartialSource = ""
            mLastTranslatedPartial = ""
            mPendingPartialSource = null
            mSubtitleContextWindow!!.recordFinal(text, translated, sourceCode, now)
            mCaptionBuffer.add(translated, true)
            logFinalizedCue(translated)
            mDisplayStabilizer?.resetUtterance()
            renderTranslatedCaption("")
            return
        }

        mLastPartial = ""
        mLastPartialSource = ""
        mPendingPartialSource = null
        enqueueTranslation(text)
        renderTranslatedCaption("")
    }

    /** Commits a final line as-is: it cannot or does not need to be translated. */
    private fun commitUntranslated(text: String) {
        mLastPartialSource = ""
        mLastTranslatedPartial = ""
        mPendingPartialSource = null
        mCaptionBuffer.add(text, true)
        logFinalizedCue(text)
        mDisplayStabilizer?.resetUtterance()
        resolveSource(text)
        mSubtitleContextWindow!!.recordFinal(
            text, text,
            mSessionResolvedSourceCode, System.currentTimeMillis(),
        )
        renderTranslatedCaption("")
    }

    private fun stabilized(text: String): String {
        val stabilizer = mDisplayStabilizer
        return if (stabilizer != null) stabilizer.stabilize(text) else text
    }

    private fun onPartialTranslated(text: String) {
        if (text.trim().isEmpty()) return
        if (mTranslationFallbackToOriginal) {
            mLastTranslatedPartial = text
            return
        }
        if (!SubtitleTextMetrics.hasMeaningfulGrowth(text, mLastPartialSource)) return
        val now = System.currentTimeMillis()
        resolveSource(text)
        val sourceCode = mSessionResolvedSourceCode
        val targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget)
        val contextPrefix = mSubtitleContextWindow!!.effectiveContextPrefix(sourceCode, now)
        val cached = mSubtitleContextWindow!!.getCached(sourceCode, targetCode, contextPrefix, text)
        if (cached != null) {
            mLastTranslatedPartial = stabilized(cached)
            mLastPartialSource = text
            return
        }
        val sinceLast = now - mLastPartialTranslateTimeMs
        val action = SubtitlePartialPolicy.decide(mPartialBusy, sinceLast)
        if (action == SubtitlePartialPolicy.Action.WAIT) {
            mPendingPartialSource = text
            return
        }
        if (action == SubtitlePartialPolicy.Action.DEFER) {
            mPendingPartialSource = text
            val pending = text
            val gen = mTranslationQueue.generation()
            mMainHandler.postDelayed({
                if (gen != mTranslationQueue.generation() || mOverlayHost == null) {
                    return@postDelayed
                }
                if (mPendingPartialSource === pending) {
                    mPendingPartialSource = null
                    onPartialTranslated(pending)

                    renderTranslatedCaption("")
                }
            }, SubtitlePartialPolicy.deferDelayMs(sinceLast))
            return
        }
        triggerPartialTranslation(text, sourceCode, targetCode, contextPrefix, now)
    }

    private fun triggerPartialTranslation(
        text: String,
        sourceCode: String?,
        targetCode: String?,
        contextPrefix: String,
        now: Long,
    ) {
        mPartialBusy = true
        mLastPartialSource = text
        mLastPartialTranslateTimeMs = now
        mPendingPartialSource = null
        val gen = mTranslationQueue.generation()
        val uttGen = mUtteranceGeneration

        val window = mSubtitleContextWindow
        val payload = if (window != null) window.buildPayload(text, sourceCode, now) else text
        mTranslator!!.translate(payload, sourceCode, targetCode, object : SubtitleTranslator.Callback {
            override fun onSuccess(translated: String?) {
                mMainHandler.post {
                    if (gen != mTranslationQueue.generation()) return@post
                    mPartialBusy = false
                    if (uttGen != mUtteranceGeneration) {
                        drainPendingPartial()
                        return@post
                    }
                    mLastTranslatedPartial = stabilized(
                        extractedTranslation(
                            translated, sourceCode, targetCode, contextPrefix, text,
                        ),
                    )
                    renderTranslatedCaption("")
                    drainPendingPartial()
                }
            }

            override fun onFailure(error: Throwable) {
                mMainHandler.post {
                    if (gen != mTranslationQueue.generation()) return@post
                    mPartialBusy = false
                    if (uttGen == mUtteranceGeneration) {
                        mLastTranslatedPartial = text
                        renderTranslatedCaption("")
                    }
                    drainPendingPartial()
                }
            }

            override fun onUnavailable() {
                mMainHandler.post {
                    if (gen != mTranslationQueue.generation()) return@post
                    markTranslationUnavailable()
                }
            }
        })
    }

    private fun resolveSource(text: String) {
        val sc = SourceLanguageResolver.resolve(
            text, mSubtitleSourceLanguage,
            mModelLanguage, mSessionResolvedSourceCode,
        )
        if (sc != null) mSessionResolvedSourceCode = sc
    }

    private fun enqueueTranslation(text: String) {
        mTranslationQueue.enqueue(text)
        pumpTranslationQueue()
    }

    private fun pumpTranslationQueue() {
        val translator = mTranslator ?: return
        val job = mTranslationQueue.begin() ?: return
        val sourceCode = SourceLanguageResolver.resolve(
            job.text, mSubtitleSourceLanguage, mModelLanguage, mSessionResolvedSourceCode,
        )
        if (sourceCode != null) mSessionResolvedSourceCode = sourceCode
        val targetCode = SubtitleTranslationTargets.languageCode(mTranslationTarget)
        val now = System.currentTimeMillis()
        val contextPrefix = mSubtitleContextWindow?.effectiveContextPrefix(sourceCode, now) ?: ""

        val cached = mSubtitleContextWindow?.getCached(sourceCode, targetCode, contextPrefix, job.text)
        if (cached != null) {
            mMainHandler.post { applyTranslation(job, cached) }
            return
        }
        val payload = mSubtitleContextWindow?.buildPayload(job.text, sourceCode, now) ?: job.text
        translator.translate(payload, sourceCode, targetCode, object : SubtitleTranslator.Callback {
            override fun onSuccess(translated: String?) {
                mMainHandler.post {
                    if (!mTranslationQueue.isCurrent(job)) {
                        // Stale callback from a dead session: it must
                        // neither apply anything nor release the new
                        // session's queue lock — finish() only frees the
                        // lock for the current job.
                        mTranslationQueue.finish(job)
                        pumpTranslationQueue()
                        return@post
                    }
                    applyTranslation(
                        job, extractedTranslation(
                            translated, sourceCode, targetCode, contextPrefix, job.text,
                        ),
                    )
                }
            }

            override fun onFailure(error: Throwable) {
                mMainHandler.post {
                    if (!mTranslationQueue.isCurrent(job)) {
                        mTranslationQueue.finish(job)
                        pumpTranslationQueue()
                        return@post
                    }
                    applyTranslation(job, job.text)
                }
            }

            override fun onUnavailable() {
                mMainHandler.post {
                    if (!mTranslationQueue.isCurrent(job)) return@post
                    markTranslationUnavailable()
                }
            }
        })
    }

    private fun extractedTranslation(
        translated: String?,
        sourceCode: String?,
        targetCode: String?,
        contextPrefix: String,
        text: String,
    ): String {
        val window = mSubtitleContextWindow
        val extracted = if (window != null) {
            window.extractTranslated(translated)
        } else {
            translated?.trim() ?: ""
        }
        if (window != null) {
            window.putCached(sourceCode, targetCode, contextPrefix, text, extracted)
        }
        return extracted
    }

    private fun drainPendingPartial() {
        val pending = mPendingPartialSource
        mPendingPartialSource = null
        if (pending != null) onPartialTranslated(pending)
    }

    private fun markTranslationUnavailable() {
        mTranslationFallbackToOriginal = true
        if (mTranslationUnavailableNotified) return
        mTranslationUnavailableNotified = true
        UiNotify.longToast(this, R.string.subs_translation_unavailable)
    }

    private fun applyTranslation(job: SubtitleTranslationQueue.Job, translated: String) {
        if (!mTranslationQueue.finish(job)) {
            pumpTranslationQueue()
            return
        }
        resolveSource(job.text)
        mSubtitleContextWindow?.recordFinal(
            job.text, translated,
            mSessionResolvedSourceCode, System.currentTimeMillis(),
        )
        mLastPartialSource = ""
        mLastTranslatedPartial = ""
        mPendingPartialSource = null
        mCaptionBuffer.add(translated, true)
        logFinalizedCue(translated)
        mDisplayStabilizer?.resetUtterance()
        renderTranslatedCaption("")
        pumpTranslationQueue()
    }

    private fun renderTranslatedCaption(partial: String) {
        if (mOverlayHost == null) return
        val measurer = mCaptionMeasurer ?: return
        val tail = if (partial.isEmpty()) mLastTranslatedPartial else partial
        val (state, newStart) = SubtitleCaptionAdapter.translatedState(
            mCaptionBuffer.text(), tail, mCaptionBuffer.windowStart(), mMaxLines, measurer,
        )
        mCaptionBuffer.setWindowStart(newStart)
        pushCaption(state)
    }

    private fun updateDisplay(partial: String) {
        val full = if (partial.isEmpty()) {
            mCommitted.text()
        } else if (mCommitted.length() == 0) {
            partial
        } else {
            mCommitted.text() + " " + partial
        }

        val fullEndAbs = mCommitted.base() + full.length
        if (fullEndAbs < mDisplayedEndAbs) return
        mDisplayedEndAbs = fullEndAbs

        val measurer = mCaptionMeasurer ?: return
        val (state, newStartAbs) = SubtitleCaptionAdapter.plainState(
            full, mWindowStartAbs, mCommitted.base(), mMaxLines, measurer,
        )
        mWindowStartAbs = newStartAbs
        pushCaption(state)
    }

    /** Publishes one display snapshot to the caption surface. A no-op
     * once the overlay is gone (the View-era code wrote to the text
     * view the same calls were guarded against losing). */
    private fun pushCaption(state: SubtitleCaptionState) {
        mOverlayHost?.captionState?.value = state
    }

    private fun createNotificationChannel() {
        Notifications.ensureChannel(this, CHANNEL_ID, R.string.section_subs, 0)
    }

    private fun createNotification(): Notification {
        createNotificationChannel()

        val stopIntent = Intent(this, LiveSubtitleService::class.java)
        stopIntent.action = ACTION_STOP
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE,
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.subs_notification_active))
            .setContentText(getString(R.string.subs_notification_recording))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.subs_notification_stop), stopPendingIntent,
                ).build(),
            )
            .build()
    }

    override fun onDestroy() {
        stopSubtitleSession()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout triggered (type=$fgsType, startId=$startId)")
        stopSubtitleSession()
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private external fun initNative(service: LiveSubtitleService)
    private external fun cleanupNative()
    private external fun pushAudio(data: FloatArray, length: Int)

    companion object {
        private val SRT_SAVE_EXECUTOR = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            val t = Thread(r, "subtitle-srt-save")
            t.isDaemon = true
            t
        }
        private const val TAG = "LiveSubtitleService"
        const val ACTION_START = "com.marodriguezd.auratranscribe.START_SUBTITLES"
        const val ACTION_STOP = "com.marodriguezd.auratranscribe.STOP_SUBTITLES"
        private const val CHANNEL_ID = "LiveSubtitlesChannel"
        private const val NOTIFICATION_ID = 12345

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }

        private fun stopQuietly(record: AudioRecord?) {
            if (record == null) return
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
            } catch (ignored: Exception) {
            }
        }

        private fun releaseRecord(record: AudioRecord?) {
            if (record == null) return
            stopQuietly(record)
            try {
                record.release()
            } catch (ignored: Exception) {
            }
        }
    }
}
