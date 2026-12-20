package com.marodriguezd.auratranscribe

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.util.Log
import java.io.File
import java.util.Collections
import java.util.function.Consumer

class VoiceRecognitionService : RecognitionService() {

    /** This surface's microphone-route hold (tanda C M8). */
    private val micRouteOwner = Any()

    /** Whether this service currently holds the route (B4): the
     *  release paths below fire on stop/cancel/destroy/results/
     *  error alike, most of them without a matching acquire in
     *  this session. The arbiter already makes an unmatched
     *  release a no-op; the flag keeps the pairing explicit here
     *  too, so the service only ever releases what it took. */
    private var micRouteHeld = false

    private fun releaseMicRoute() {
        if (!micRouteHeld) return
        micRouteHeld = false
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mCallback: Callback? = null
    private val session = RecognitionSessionPolicy()

    /** Snippet cache for [postResults]: the same pattern the
     * bubble keeps — loaded off the main thread by
     * [refreshSnippetsAsync] and reloaded whenever the
     * `snippets` marker changes on disk, so the delivery path
     * never does file I/O. */
    @Volatile
    private var mSnippets: List<SnippetStore.Snippet> = Collections.emptyList()

    @Volatile
    private var mSnippetsLoadedMtime = -1L

    override fun onCreate() {
        super.onCreate()
        refreshSnippetsAsync()
        try {
            initNative(this)
        } catch (t: Throwable) {
            Log.e(TAG, "initNative failed", t)
        }
    }

    override fun onStartListening(recognizerIntent: Intent, callback: Callback) {
        val sessionId = session.begin()
        mCallback = callback

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "RECORD_AUDIO not granted — open the app to grant it")
            safeError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }

        try {
            val sm = SettingsManager(this)
            if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode(), micRouteOwner)) {
                Log.w(TAG, "Bluetooth-only routing failed; aborting recognition start")
                safeError(SpeechRecognizer.ERROR_CLIENT)
                return
            }
            micRouteHeld = true
            startListening(this, sessionId)
        } catch (t: Throwable) {
            Log.e(TAG, "startListening failed", t)
            releaseMicRoute()
            safeError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    override fun onStopListening(callback: Callback) {
        releaseMicRoute()
        try {
            stopListening()
        } catch (t: Throwable) {
            Log.e(TAG, "stopListening failed", t)
        }
    }

    override fun onCancel(callback: Callback) {
        releaseMicRoute()
        PostProcessor.cancelAllFor(this)
        session.cancel()
        try {
            cancelNative()
        } catch (t: Throwable) {
            Log.e(TAG, "cancel failed", t)
        }
    }

    override fun onDestroy() {
        releaseMicRoute()
        PostProcessor.cancelAllFor(this)
        session.cancel()
        try {
            destroyNative()
        } catch (t: Throwable) {
            Log.e(TAG, "destroyNative failed", t)
        }
        super.onDestroy()
    }

    private fun dispatch(sessionId: Int, action: Consumer<Callback>) {
        if (!session.accepts(sessionId)) return
        mainHandler.post {
            if (!session.accepts(sessionId)) return@post
            val cb = mCallback ?: return@post
            action.accept(cb)
        }
    }

    fun onReadyForSpeech(sessionId: Int) {
        dispatch(sessionId) { cb ->
            try {
                cb.readyForSpeech(Bundle())
            } catch (ignored: RemoteException) {
            }
        }
    }

    fun onBeginningOfSpeech(sessionId: Int) {
        dispatch(sessionId) { cb ->
            try {
                cb.beginningOfSpeech()
            } catch (ignored: RemoteException) {
            }
        }
    }

    fun onRmsChanged(rmsdB: Float, sessionId: Int) {
        dispatch(sessionId) { cb ->
            try {
                cb.rmsChanged(rmsdB)
            } catch (ignored: RemoteException) {
            }
        }
    }

    fun onEndOfSpeech(sessionId: Int) {
        dispatch(sessionId) { cb ->
            try {
                cb.endOfSpeech()
            } catch (ignored: RemoteException) {
            }
        }
    }

    fun onPartialText(text: String?, sessionId: Int) {
        dispatch(sessionId) { cb ->
            if (!RecognitionSessionPolicy.isUsablePartial(text)) return@dispatch
            try {
                cb.partialResults(hypothesisBundle(text))
            } catch (ignored: RemoteException) {
            }
        }
    }

    fun onResults(text: String?, sessionId: Int) {
        if (!session.accepts(sessionId)) return
        mainHandler.post {
            if (!session.accepts(sessionId)) return@post
            AudioDeviceManager.releaseMicrophone(this@VoiceRecognitionService, micRouteOwner)
            val cb = mCallback ?: return@post

            deliverResults(cb, text, sessionId)
            mCallback = null
        }
    }

    private fun deliverResults(cb: Callback, text: String?, sessionId: Int) {
        val settings = SettingsManager(this)

        if (settings.isPostProcessSwitchedOn()) {
            PostProcessor(
                settings, mainHandler,
                { session.accepts(sessionId) },
                this
            ).process(text, object : PostProcessor.PostProcessCallback {
                override fun onSuccess(refinedText: String) {
                    if (!session.accepts(sessionId)) return
                    postResults(
                        cb, RecognitionSessionPolicy.preferredText(refinedText, text),
                        text
                    )
                }

                override fun onError(error: String) {
                    if (!session.accepts(sessionId)) return

                    if (BuildConfig.DEBUG) {
                        Log.w(TAG, "Post-process failed, delivering raw text: " + error)
                    }
                    postResults(cb, text, text)
                }
            })
        } else {
            postResults(cb, text, text)
        }
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * `snippets` file changed since the last load (a `stat`
     * per call, never a read on the main thread). The dictation being
     * delivered right now still expands against the previous cache; an
     * edit made in the Snippets screen is picked up by the next dictation
     * at the latest — the same semantics as the bubble's cache.
     */
    private fun refreshSnippetsAsync() {
        MarkerIo.executor().execute {
            val file = File(filesDir, MarkerStore.SNIPPETS)
            if (file.lastModified() == mSnippetsLoadedMtime) return@execute
            val loaded = SnippetStore.load(filesDir)
            mSnippets = loaded
            mSnippetsLoadedMtime = file.lastModified()
        }
    }

    /**
     * @param rawText the transcript exactly as onResults received it from
     *        the engine, before post-processing and snippet expansion
     *        (the engine's cleanup and proximity correction have
     *        already run on it); recorded alongside the result so the
     *        history can show what the pipeline changed.
     */
    private fun postResults(cb: Callback, text: String?, rawText: String?) {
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
        // the history record below and the delivered results both
        // carry the expanded text.
        refreshSnippetsAsync()
        out = SnippetExpander.expand(out, mSnippets)
        // The recognition service feeds the same on-device history as the
        // bubble (feat/history-complete); record() is asynchronous and
        // ignores blank text.
        DictationHistory.record(
            this, out,
            DictationHistory.SURFACE_SERVICE, DictationHistory.UNKNOWN_DURATION_MS,
            rawText
        )
        try {
            cb.results(hypothesisBundle(out))
        } catch (ignored: RemoteException) {
        }
    }

    fun onError(errorCode: Int, sessionId: Int) {
        if (!session.accepts(sessionId)) return
        mainHandler.post {
            if (!session.accepts(sessionId)) return@post
            // The engine killed a recognition in flight: the
            // history gains the failed entry (M7c-4), so the
            // attempt is visible instead of vanishing. The
            // start-refusal path (safeError: permissions, client
            // errors before any session) records nothing — no
            // dictation was ever in flight there.
            DictationHistory.recordFailed(
                this@VoiceRecognitionService, DictationHistory.SURFACE_SERVICE
            )
            AudioDeviceManager.releaseMicrophone(this@VoiceRecognitionService, micRouteOwner)
            val cb = mCallback ?: return@post
            try {
                cb.error(errorCode)
            } catch (ignored: RemoteException) {
            }
            mCallback = null
        }
    }

    fun onStatusUpdate(status: String?) {
        Log.d(TAG, "engine: " + status)
    }

    private fun safeError(errorCode: Int) {
        val cb = mCallback ?: return
        try {
            cb.error(errorCode)
        } catch (ignored: RemoteException) {
        }
        mCallback = null
    }

    private external fun initNative(service: VoiceRecognitionService)
    private external fun startListening(service: VoiceRecognitionService, sessionId: Int)
    private external fun stopListening()
    private external fun cancelNative()
    private external fun destroyNative()

    companion object {
        private const val TAG = "OfflineVoiceInput"

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }

        @JvmStatic
        private fun hypothesisBundle(text: String?): Bundle {
            val hypotheses = ArrayList<String?>()
            hypotheses.add(text)
            val bundle = Bundle()
            bundle.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, hypotheses)
            return bundle
        }
    }
}
