package com.marodriguezd.auratranscribe

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class RecognizeActivity : AppCompatActivity() {

    /** This surface's microphone-route hold (tanda C M8). */
    private val micRouteOwner = Any()

    private lateinit var status: TextView
    private var isRecording = false
    private var resultPending = false

    @Volatile
    private var currentSessionId = 0
    private var micLevel: MicLevelView? = null
    private val audioPauser = AudioFocusRequester()
    private var pauseAudioActive = false

    /** Snippet cache for [deliverResult]: the same pattern the
     * bubble keeps — loaded off the UI thread by
     * [refreshSnippetsAsync] and reloaded whenever the
     * `snippets` marker changes on disk, so the delivery path
     * never does file I/O. */
    private val mSnippetCache = SnippetCache()

    /** True while this surface waits on the in-place mic prompt it
     *  launched from onCreate; the prompt's answer either starts the
     *  dictation or settles on the permission message. */
    private var pendingPermissionStart = false

    private val micPermissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (pendingPermissionStart) {
                pendingPermissionStart = false
                if (result[android.Manifest.permission.RECORD_AUDIO] == true) {
                    // Granted at the prompt: start the dictation this
                    // surface was opened for.
                    startDictation()
                } else {
                    // Denied: the message stays and the screen-on hold
                    // is released — the old dead end's rest state, with
                    // no re-ask loop from here.
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    status.setText(getString(R.string.rec_mic_permission_required))
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.recognize_activity)

        SystemBars.pad(findViewById(R.id.root))

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        refreshSnippetsAsync()

        // The panel and its record well wear the Lamé squircle
        // itself (LENGUAJE.md §3.11, Fase A): the panel in the
        // overlay register of MonolithFloating, the well in the
        // acoustic invariant, and the level meter in the mark's
        // green — the dark register in both schemes, because the
        // panel floats over other apps.
        findViewById<View>(R.id.voice_panel).background =
            AuraSquircleDrawable.voicePanel(this)
        findViewById<View>(R.id.record_disc).background =
            AuraSquircleDrawable.recordWell(this)

        micLevel = findViewById(R.id.mic_level)
        micLevel?.setColor(ContextCompat.getColor(this, R.color.aura_mark))
        status = findViewById(R.id.txt_status)

        val micIcon = findViewById<ImageView>(R.id.mic_icon)
        AudioDeviceManager.shouldShowHeadsetIconAsync(this) { isBt ->
            if (micIcon != null && !isFinishing() && !isDestroyed()) {
                micIcon.setImageResource(if (isBt) R.drawable.ic_headset else R.drawable.ic_mic)
            }
        }

        findViewById<View>(R.id.btn_close).setOnClickListener { cancelAndClose() }

        findViewById<View>(R.id.root).setOnClickListener { finishRecording() }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            // Ask in place instead of dying on the message: the
            // prompt's answer either starts the dictation (granted)
            // or settles on this same message with the screen-on
            // hold released (denied).
            status.setText(getString(R.string.rec_mic_permission_required))
            pendingPermissionStart = true
            micPermissionLauncher.launch(
                arrayOf(android.Manifest.permission.RECORD_AUDIO)
            )
            return
        }

        startDictation()
    }

    /** Starts the dictation once the mic permission is known to be
     *  held: straight from onCreate when it already was, or from the
     *  in-place prompt's answer when it was just granted. */
    private fun startDictation() {
        initNative(this)
        val sm = SettingsManager(this)
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode(), micRouteOwner)) {
            status.setText(getString(R.string.mic_bluetooth_unavailable))
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        isRecording = true
        status.setText(getString(R.string.rec_listening_tap_stop))
        if (isPauseAudioEnabled()) {
            audioPauser.request(this)
            pauseAudioActive = true
        }
        startRecording(isAutoStopEnabled(), ++currentSessionId)
    }

    private fun cancelAndClose() {
        isRecording = false
        resultPending = false
        currentSessionId++
        try {
            cancelRecording()
        } catch (ignored: Throwable) {
        }
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        PostProcessor.cancelAllFor(this)
        if (pauseAudioActive) {
            audioPauser.abandon(this)
            pauseAudioActive = false
        }
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    private fun finishRecording() {
        if (!isRecording) return
        isRecording = false
        resultPending = true
        status.setText(getString(R.string.rec_processing))
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        stopRecording()
        if (pauseAudioActive) {
            audioPauser.abandon(this)
            pauseAudioActive = false
        }
    }

    fun onAutoStop(sessionId: Int) {
        if (sessionId != currentSessionId) return
        runOnUiThread {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) {
                return@runOnUiThread
            }
            finishRecording()
        }
    }

    override fun onStop() {
        super.onStop()

        if (isRecording && !isFinishing()) {
            isRecording = false
            resultPending = false
            currentSessionId++
            try {
                cancelRecording()
            } catch (ignored: Throwable) {
            }
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            if (pauseAudioActive) {
                audioPauser.abandon(this)
                pauseAudioActive = false
            }
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
    }

    override fun onDestroy() {
        currentSessionId++
        if (isRecording || resultPending) {
            isRecording = false
            resultPending = false
            try {
                cancelRecording()
            } catch (ignored: Throwable) {
            }
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        }
        super.onDestroy()
        if (pauseAudioActive) {
            audioPauser.abandon(this)
            pauseAudioActive = false
        }
        try {
            cleanupNative()
        } catch (ignored: Throwable) {
        }

        PostProcessor.cancelAllFor(this)
    }

    fun onStatusUpdate(s: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        runOnUiThread {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) {
                return@runOnUiThread
            }
            showStatus(s)
        }
    }

    fun onStatusUpdate(s: String?) {
        runOnUiThread {
            if (isFinishing() || isDestroyed()) return@runOnUiThread
            showStatus(s)
        }
    }

    private fun showStatus(s: String?) {
        if (s != null && s.startsWith("Error")) {
            if (NativeSessionPolicy.shouldCancelOnTerminalError(s, isRecording, resultPending)) {
                // A dictation was in flight and the engine killed
                // it: the history gains the failed entry (M7c-4),
                // so the attempt is visible instead of vanishing.
                // The session invalidation makes a repeated error
                // a no-op.
                DictationHistory.recordFailed(this, DictationHistory.SURFACE_POPUP)
                currentSessionId++
                try {
                    cancelRecording()
                } catch (ignored: Throwable) {
                }
            }
            resultPending = false
            if (isRecording) {
                isRecording = false
                AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            }
            if (pauseAudioActive) {
                audioPauser.abandon(this)
                pauseAudioActive = false
            }
        }
        val shown: String
        if ("Ready" == s) {
            shown = if (isRecording) {
                getString(R.string.rec_listening_tap_stop)
            } else {
                getString(R.string.status_ready)
            }
        } else if ("Listening..." == s) {
            shown = getString(R.string.rec_listening_tap_stop)
        } else if ("Transcribing..." == s || "Processing..." == s) {
            shown = getString(R.string.rec_processing)
        } else if ("Canceled" == s) {
            shown = getString(R.string.rec_cancelled)
        } else {
            // Engine load states and errors: classify like the Models
            // screen (ModelStatusText) — a known load state gets its
            // localised line, and anything else, including the raw
            // "Error: ..." text, becomes the friendly problem line while
            // the raw string goes to the log.
            val kind = ModelStatusText.classify(s)
            if (kind == ModelStatusText.Kind.LOADING) {
                shown = getString(R.string.models_loading)
            } else if (kind == ModelStatusText.Kind.READY) {
                shown = getString(R.string.status_ready)
            } else {
                if (s != null) Log.w(TAG, "Engine reported a problem: " + s)
                shown = getString(R.string.models_status_problem)
            }
        }
        status.setText(shown)
    }

    fun onAudioLevel(level: Float, sessionId: Int) {
        if (sessionId != currentSessionId) return
        runOnUiThread {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) {
                return@runOnUiThread
            }
            micLevel?.setLevel(level)
        }
    }

    fun onAudioLevel(level: Float) {
        onAudioLevel(level, currentSessionId)
    }

    fun onPartialText(text: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        runOnUiThread {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) {
                return@runOnUiThread
            }
            if (isRecording && text != null && text.trim { it <= ' ' }.isNotEmpty()) {
                status.setText(text)
            }
        }
    }

    fun onTextTranscribed(text: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        runOnUiThread {
            if (sessionId != currentSessionId || isFinishing() || isDestroyed()) {
                return@runOnUiThread
            }
            if (text == null || text.trim { it <= ' ' }.isEmpty()) {
                resultPending = false
                setResult(Activity.RESULT_CANCELED)
                finish()
                return@runOnUiThread
            }

            val settings = SettingsManager(this@RecognizeActivity)

            if (settings.isPostProcessSwitchedOn()) {
                status.setText(getString(R.string.rec_refining))

                if (BuildConfig.DEBUG) {
                    Log.i(
                        TAG, "Post-processing enabled, sending final transcript (" +
                            text.length + " chars) via provider=" + settings.providerId
                    )
                    Log.i(TAG, "PP-RAW: " + text)
                }

                PostProcessor(
                    settings, Handler(Looper.getMainLooper()),
                    {
                        sessionId == currentSessionId &&
                            !isFinishing() && !isDestroyed()
                    },
                    this@RecognizeActivity
                ).process(text, object : PostProcessor.PostProcessCallback {
                    override fun onSuccess(refinedText: String) {
                        if (sessionId != currentSessionId) return
                        val out = if (refinedText.trim { it <= ' ' }.isNotEmpty()) {
                            refinedText
                        } else {
                            text
                        }
                        deliverResult(out, text)
                    }

                    override fun onError(error: String) {
                        if (sessionId != currentSessionId) return
                        if (BuildConfig.DEBUG) {
                            Log.w(TAG, "Post-processing failed, delivering raw text: " + error)
                        }
                        deliverResult(text, text)
                    }
                })
            } else {
                deliverResult(text, text)
            }
        }
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * `snippets` file changed since the last load (a `stat`
     * per call, never a read on the UI thread). The dictation being
     * delivered right now still expands against the previous cache; an
     * edit made in the Snippets screen is picked up by the next dictation
     * at the latest — the same semantics as the bubble's cache.
     */
    private fun refreshSnippetsAsync() {
        mSnippetCache.refreshAsync(filesDir)
    }

    /**
     * @param rawText the transcript exactly as onTextTranscribed received
     *        it from the engine, before post-processing and snippet
     *        expansion (the engine's cleanup and proximity correction
     *        have already run on it); recorded alongside the result so
     *        the history can show what the pipeline changed.
     */
    private fun deliverResult(text: String?, rawText: String?) {
        resultPending = false
        if (text == null || text.trim { it <= ' ' }.isEmpty()) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        // The dictionary already ran inside the engine, right after
        // the deterministic cleanup and before any post-processing
        // (the proximity stage, §8.3): every delivery path converges
        // on this method (raw transcript, post-processing success,
        // post-processing error), and the text arrives corrected on
        // every one.
        var out = text
        // Snippets expand exactly once, here, on the finished text:
        // expanding after any post-processing — as the bubble's
        // deliverFinalText does — keeps the saved text verbatim, so
        // the history record below and the delivered result both
        // carry the expanded text.
        refreshSnippetsAsync()
        out = SnippetExpander.expand(out, mSnippetCache.current)
        // The popup feeds the same on-device history as the bubble
        // (feat/history-complete); record() is asynchronous and O(1) here.
        DictationHistory.record(
            applicationContext, out,
            DictationHistory.SURFACE_POPUP, DictationHistory.UNKNOWN_DURATION_MS,
            rawText
        )
        val results = ArrayList<String?>()
        results.add(out)

        val data = Intent()
        data.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results)

        setResult(Activity.RESULT_OK, data)
        finish()
    }

    private fun isPauseAudioEnabled(): Boolean {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_PAUSE_AUDIO)
    }

    private fun isAutoStopEnabled(): Boolean {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_AUTO_STOP)
    }

    private external fun initNative(activity: RecognizeActivity)
    private external fun cleanupNative()
    private external fun startRecording(autoStop: Boolean, sessionId: Int)
    private external fun stopRecording()
    private external fun cancelRecording()

    companion object {
        private const val TAG = "OfflineVoiceInput"

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }
    }
}
