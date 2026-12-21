package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.marodriguezd.auratranscribe.ui.ime.ImeCallbacks
import com.marodriguezd.auratranscribe.ui.ime.ImeRegisterSelector
import com.marodriguezd.auratranscribe.ui.ime.ImeComposeHost
import com.marodriguezd.auratranscribe.ui.ime.ImeInputView
import com.marodriguezd.auratranscribe.ui.ime.ImeKeyActions
import com.marodriguezd.auratranscribe.ui.ime.ImeUiState
import com.marodriguezd.auratranscribe.ui.theme.GlassBlurPolicy
import com.marodriguezd.auratranscribe.ui.theme.GlassWindowBlur
import com.marodriguezd.auratranscribe.ui.theme.GlassWindowKind
import java.io.File
import java.util.Collections
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * The voice keyboard: an [InputMethodService] whose input view is
 * Jetpack Compose (the 1.3.0 migration, AGENTS.md §11.5 — the IME was
 * expressly unfrozen by the maintainer on 2026-12-17).
 *
 * The service itself is unchanged in shape: it owns the recording
 * session against the Rust engine (the natives and the by-name
 * callbacks below keep their exact names and signatures, §6), the
 * post-processing funnel and the delivery funnel. What changed is
 * only the chrome: every write the View era aimed at a widget field
 * now lands in a plain field here and is pushed as one [ImeUiState]
 * snapshot through [pushImeState] — the same sites, the same order,
 * the same strings, resolved by the service exactly as before
 * (PR #115's localised status keeps a single owner). The host
 * ([ImeComposeHost]) carries the composition and applies
 * `keepScreenOn` at the push point, the one write that lives on the
 * view rather than in the content.
 *
 * Two View-era mechanisms have no counterpart, by design:
 * `suppressPpToggle` (Compose's `Switch` reports user interaction
 * only, so a programmatic state push cannot re-enter the toggle
 * callback) and the layout's ProgressBar (dead chrome: the service
 * set it GONE unconditionally). Both are recorded in §11.5's
 * migration notes and in the piece report.
 */
class RustInputMethodService : InputMethodService() {

    /** This surface's microphone-route hold (tanda C M8). */
    private val micRouteOwner = Any()

    private var imeHost: ImeComposeHost? = null
    private var viewIsNight = false

    // The snapshot's sources: the Compose twins of the widget fields
    // the View era wrote. statusText/hintText are always localised by
    // the service before they are pushed; recordEnabled is the
    // recordContainer enabled/alpha rule; partialText empty hides the
    // dictation card.
    private var statusText = ""
    private var hintText = ""
    private var partialText = ""
    private var recordEnabled = true
    private var registerChip: String? = null
    private var ppChecked = false
    private var ppEnabled = false
    private var headsetIcon = false

    private var lastRawTranscript: String? = null
    private var sessionDictationContext: DictationContext = DictationContext.EMPTY
    private var editObservation: CorrectionLearner.ObservationWindow? = null
    private val editDebounceRunnable = Runnable { flushEditObservation() }
    private val learningExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "ime-correction-learner").apply { isDaemon = true }
        }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isRecording = false
    private var resultPending = false

    @Volatile
    private var currentSessionId = 0
    private var pendingSwitchBack = false
    private var lastStatus = "Initializing..."
    private val audioPauser = AudioFocusRequester()
    private var pauseAudioActive = false
    private var inputActive = false
    private var windowVisible = false
    private var pendingCommitText: String? = null

    /** The package of the editor the parked [pendingCommitText]
     *  was dictated into (tanda C M23): the flush may only deliver
     *  to that same app, never to whatever happens to be focused
     *  when the keyboard comes back. */
    private var pendingCommitTargetPackage: String? = null

    @Volatile
    private var isDestroyed = false

    /** Snippet cache for [commitFinalText]: the same pattern the
     * bubble keeps — loaded off the main thread by
     * [refreshSnippetsAsync] and reloaded whenever the `snippets`
     * marker changes on disk, so the commit path never does file I/O. */
    @Volatile
    private var mSnippets: List<SnippetStore.Snippet> = Collections.emptyList()

    @Volatile
    private var mSnippetsLoadedMtime = -1L

    private val keyActions = ImeKeyActions(
        inputConnection = { currentInputConnection },
        editorInfo = { currentInputEditorInfo },
        switchKeyboard = { switchToPreviousInputMethodSafe() },
    )

    private val cancelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.d(TAG, "Received cross-process cancel, aborting in-flight PP calls")
            PostProcessor.cancelAll()

            mainHandler.post {
                if (!isRecording &&
                    (statusText == getString(R.string.ime_refining) ||
                        statusText == getString(R.string.ime_processing))
                ) {
                    statusText = getString(R.string.ime_tap_to_record)
                    hintText = getString(R.string.ime_tap_to_record)
                    recordEnabled = true
                    resultPending = false
                    pushImeState()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service onCreate")
        try {
            initNative(this)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in initNative", t)
        }
        refreshSnippetsAsync()

        val cancelFilter = IntentFilter(PostProcessor.CANCEL_ACTION)
        ContextCompat.registerReceiver(
            this, cancelReceiver, cancelFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onCreateInputView(): View {
        Log.d(TAG, "onCreateInputView")
        try {
            val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
            viewIsNight = ThemePrefs.isNight(night)

            // A re-created input view replaces the old host wholesale
            // (the theme-change path in onStartInputView): dispose
            // first, or the old registry and store leak.
            imeHost?.dispose()
            val host = ImeComposeHost(night)
            imeHost = host
            host.darkTheme.value = viewIsNight

            val callbacks = ImeCallbacks(
                onRecordTap = { onRecordTapped() },
                onCancel = { cancelCurrentTranscription() },
                onSwitchKeyboard = { onSwitchKeyboardTapped() },
                onBackspace = { keyActions.backspace() },
                onSpace = { keyActions.space() },
                onEnter = { keyActions.enterOrEditorAction() },
                onPpToggle = { checked -> onPpToggleChanged(checked) },
                onRegisterSelected = { id -> onRegisterSelected(id) },
            )
            host.create()
            host.setContent { ImeInputView(host, callbacks) }

            // The View era wired the PP toggle at this point: the
            // fresh switch started disabled and unchecked, then the
            // async sync landed the real state. Same here.
            ppEnabled = false
            ppChecked = false
            syncPostProcessToggle()
            refreshRegisterChip()
            // tintRecordButton(false): the circle tint itself is
            // derived in the composition from the recording state;
            // the icon choice is the service-side read it made.
            headsetIcon = AudioDeviceManager.shouldShowHeadsetIcon(this)
            updateUiState()
            applyImeWindowBlur()
            // The frame, not the bare ComposeView: the frame is
            // what installs the host's owners on the window anchor
            // at attach time (see ImeComposeHost / ImeInputAnchorFrame).
            return host.inputView
        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreateInputView", e)
            val errorView = TextView(this)
            errorView.text = getString(R.string.ime_error_loading_keyboard, e.message)
            return errorView
        }
    }

    /**
     * The IME window's frosted glass (V6R): the window is this
     * service's own `SoftInputWindow` — a `Dialog` created in
     * `InputMethodService` whose `LayoutParams` the framework
     * itself writes through `Window.setAttributes`, and whose
     * only reconfiguration callback (`onConfigureWindow`) adjusts
     * the layout size — so the blur-behind knobs the visual kit's
     * [GlassBlurPolicy] names for the IME kind are this service's
     * to set, through the same [GlassWindowBlur] applier the
     * bubble's overlay uses. Where the platform offers no
     * cross-window blur the policy answers radius 0, which clears
     * both knobs and leaves the V0–V6 tint standing alone.
     * Applied at input-view creation and on every window show, so
     * a runtime change of the device's blur state is followed.
     */
    private fun applyImeWindowBlur() {
        val win = window?.window ?: return
        val radiusPx = GlassBlurPolicy.blurBehindRadiusPx(
            GlassWindowKind.IME,
            Build.VERSION.SDK_INT,
            isCrossWindowBlurAvailable(),
            resources.displayMetrics.density,
        )
        val attrs = win.attributes
        GlassWindowBlur.apply(attrs, radiusPx)
        win.setAttributes(attrs)
    }

    /** The overlay services' reading, same shape: API 31+ and the
     * device's cross-window blur on; any failure reads as off. */
    private fun isCrossWindowBlurAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val wm = getSystemService(WindowManager::class.java) ?: return false
        return try {
            wm.isCrossWindowBlurEnabled
        } catch (t: Throwable) {
            false
        }
    }

    /** Pushes the current snapshot to the host (which also applies
     * `keepScreenOn` from the recording state — the View era set it
     * on the input view inside `updateRecordButtonUI`). Called at
     * every site that wrote a widget in the View era. */
    private fun pushImeState() {
        imeHost?.pushState(
            ImeUiState(
                statusText = statusText,
                hintText = hintText,
                recording = isRecording,
                resultPending = resultPending,
                recordEnabled = recordEnabled,
                partialText = partialText,
                ppChecked = ppChecked,
                ppEnabled = ppEnabled,
                headsetIcon = headsetIcon,
                register = registerChip,
            ),
        )
    }

    /** The register selector's read: the chip for the active
     *  prompt profile, refreshed when the input view is created —
     *  the profile can only change through this selector or the
     *  app's Style screen, and returning from the app re-creates
     *  or re-shows the view. */
    private fun refreshRegisterChip() {
        registerChip = ImeRegisterSelector.selectedChip(
            SettingsManager(this).activePromptProfileId,
        )
    }

    /** A register chip's tap: mirror it into the snapshot and
     *  write the active prompt profile — the Style screen's own
     *  write, so the two surfaces never disagree. */
    private fun onRegisterSelected(id: String) {
        registerChip = id
        pushImeState()
        SettingsManager(this).setActivePromptProfileId(id)
    }

    private fun onPpToggleChanged(isChecked: Boolean) {
        // The switch's checked state flips with the tap before this
        // runs (the widget did the same); mirror it into the snapshot.
        ppChecked = isChecked
        pushImeState()
        val settingsManager = SettingsManager(this)
        if (!isChecked) {
            settingsManager.setPostProcessEnabledAsync(false)
            if (!isRecording && statusText == getString(R.string.ime_refining)) {
                currentSessionId++
                PostProcessor.cancelAllFor(this)
                val raw = lastRawTranscript
                if (raw != null && raw.trim().isNotEmpty()) {
                    commitFinalText(raw)
                }
            }
            return
        }

        settingsManager.readPostProcessConfigured(
            Executor { r -> mainHandler.post(r) },
            Consumer { usable ->
                if (isDestroyed) return@Consumer
                if (!ppChecked) return@Consumer
                if (!usable) {
                    ppChecked = false
                    pushImeState()
                    settingsManager.setPostProcessEnabledAsync(false)
                    val guidanceRes = if (SettingsManager.PROVIDER_LOCAL_LLM ==
                        settingsManager.providerId
                    ) {
                        R.string.pp_local_model_required
                    } else {
                        R.string.pp_not_configured_prompt
                    }
                    UiNotify.longToast(this, guidanceRes)
                    return@Consumer
                }
                settingsManager.setPostProcessEnabledAsync(true)
            },
        )
    }

    private fun syncPostProcessToggle() {
        val host = imeHost ?: return
        val settingsManager = SettingsManager(this)
        settingsManager.readPostProcessEnabled(
            Executor { r -> mainHandler.post(r) },
            Consumer { enabled ->
                // The View era compared the captured widget against
                // the field: a sync that lands after the input view
                // was re-created belongs to the dead view and drops.
                if (host !== imeHost || isDestroyed) return@Consumer
                ppChecked = enabled
                ppEnabled = true
                pushImeState()
            },
        )
    }

    private fun onSwitchKeyboardTapped() {
        if (isRecording) {
            pendingSwitchBack = true
            resultPending = true
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            stopRecording()
            abandonPauseAudio()
            updateRecordButtonUI(false)
        } else {
            switchToPreviousInputMethodSafe()
        }
    }

    private fun onRecordTapped() {
        if (!recordEnabled) return

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            statusText = getString(R.string.ime_no_mic_permission)
            hintText = getString(R.string.ime_open_app_for_permission)
            pushImeState()
            return
        }

        if (isRecording) {
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            stopRecording()
            abandonPauseAudio()

            resultPending = true
            updateRecordButtonUI(false)
            return
        }

        beginRecordingSession(isAutoStopEnabled(), isPauseAudioEnabled())
    }

    private fun beginRecordingSession(autoStop: Boolean, pause: Boolean): Boolean {
        if (pause) {
            audioPauser.request(this)
            pauseAudioActive = true
        }
        if (!AudioDeviceManager.acquireMicrophone(this, SettingsManager(this).getMicMode(), micRouteOwner)) {
            abandonPauseAudio()
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
            statusText = getString(R.string.mic_bluetooth_unavailable)
            pushImeState()
            return false
        }
        cancelEditObservation()
        sessionDictationContext = captureDictationContext()
        try {
            setEphemeralContext(sessionDictationContext.toEphemeralContextText())
        } catch (ignored: Throwable) {
        }
        startRecording(autoStop, ++currentSessionId)
        updateRecordButtonUI(true)
        return true
    }

    override fun onWindowShown() {
        super.onWindowShown()
        val wasVisible = windowVisible
        windowVisible = true
        sWindowVisible = true
        imeHost?.windowVisible?.value = true
        // Re-apply on every show: the device's cross-window-blur
        // state can change while the service lives (battery saver),
        // and the policy's answer follows it.
        applyImeWindowBlur()
        val sm = SettingsManager(this)
        AudioDeviceManager.prewarmMicrophone(this, sm.getMicMode())

        if (isRecording) {
            updateRecordButtonUI(true)
            return
        }
        if (wasVisible) return
        Thread({
            val autoRecord = File(filesDir, "auto_record").exists()
            val pause = autoRecord && isPauseAudioEnabled()
            val autoStop = autoRecord && isAutoStopEnabled()
            mainHandler.post {
                if (isDestroyed || !windowVisible || isRecording) return@post
                if (!autoRecord) return@post
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    return@post
                }
                beginRecordingSession(autoStop, pause)
            }
        }, "marker-read").start()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        windowVisible = false
        sWindowVisible = false
        imeHost?.windowVisible?.value = false
        if (isRecording) {
            if (isStopOnHideEnabled()) {
                try {
                    currentSessionId++
                    cancelRecording()
                } catch (t: Throwable) {
                    Log.w(TAG, "cancelRecording failed, falling back to stopRecording", t)
                    try {
                        stopRecording()
                    } catch (ignored: Throwable) {
                    }
                }
                AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
                resultPending = false
                updateRecordButtonUI(false)
            } else {
                return
            }
        } else {
            AudioDeviceManager.cancelPrewarm(this)
        }
        abandonPauseAudio()
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        inputActive = true
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputActive = true
        if (imeHost != null) syncPostProcessToggle()

        if (imeHost != null &&
            ThemePrefs.isNight(ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))) !=
            viewIsNight
        ) {
            setInputView(onCreateInputView())
        }

        flushPendingText()
    }

    override fun onFinishInput() {
        flushEditObservation()
        super.onFinishInput()
        inputActive = false
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd,
            candidatesStart, candidatesEnd,
        )
        val observation = editObservation
        if (observation == null || isRecording || isDestroyed) return
        val ei = currentInputEditorInfo
        if (ei != null && isSensitiveInputType(ei.inputType)) {
            cancelEditObservation()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (observation.isExpired(now)) {
            cancelEditObservation()
            return
        }
        val ic = currentInputConnection ?: return
        val observed = readSurroundingTextSafely(ic)
        if (observed.isNotEmpty() && observation.onEdit(observed, now)) {
            mainHandler.removeCallbacks(editDebounceRunnable)
            mainHandler.postDelayed(editDebounceRunnable, CorrectionLearner.DEBOUNCE_MS)
        }
    }

    private fun abandonPauseAudio() {
        if (pauseAudioActive) {
            audioPauser.abandon(this)
            pauseAudioActive = false
        }
    }

    private fun updateRecordButtonUI(recording: Boolean) {
        isRecording = recording

        // tintRecordButton: the tint colours are derived in the
        // composition from the recording state; the headset read is
        // the service-side half of that write.
        headsetIcon = AudioDeviceManager.shouldShowHeadsetIcon(this)
        if (recording) {
            resultPending = false
            lastRawTranscript = null
            statusText = getString(R.string.ime_listening)
            hintText = getString(R.string.ime_tap_to_stop)
        } else {
            statusText = getString(R.string.ime_processing)
            hintText = getString(R.string.ime_tap_to_record)
            imeHost?.audioLevel?.value = 0f
            clearPartialText()
        }
        pushImeState()
    }

    private fun switchToPreviousInputMethodSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) switchToPreviousInputMethod()
    }

    override fun onDestroy() {
        currentSessionId++
        windowVisible = false
        sWindowVisible = false
        sessionDictationContext = DictationContext.EMPTY
        cancelEditObservation()
        learningExecutor.shutdown()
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
        isDestroyed = true

        imeHost?.dispose()
        imeHost = null
        try {
            cleanupNative()
        } catch (ignored: Throwable) {
        }
        abandonPauseAudio()

        PostProcessor.cancelAllFor(this)
        try {
            unregisterReceiver(cancelReceiver)
        } catch (ignored: Throwable) {
        }
    }

    private external fun initNative(service: RustInputMethodService)
    private external fun cleanupNative()
    private external fun setEphemeralContext(context: String)
    private external fun startRecording(autoStop: Boolean, sessionId: Int)
    private external fun stopRecording()
    private external fun cancelRecording()

    fun onAutoStop(sessionId: Int) {
        if (sessionId != currentSessionId) return
        mainHandler.post {
            if (sessionId != currentSessionId || isDestroyed) return@post
            if (isRecording) {
                AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
                stopRecording()
                abandonPauseAudio()
                resultPending = true
                updateRecordButtonUI(false)
            }
        }
    }

    fun onStatusUpdate(status: String?) {
        mainHandler.post {
            if (isDestroyed) return@post
            applyStatus(status)
        }
    }

    fun onStatusUpdate(status: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        mainHandler.post {
            if (sessionId != currentSessionId || isDestroyed) return@post
            applyStatus(status)
        }
    }

    private fun applyStatus(status: String?) {
        Log.d(TAG, "Status: $status")
        lastStatus = status ?: ""

        if (NativeSessionPolicy.shouldCancelOnTerminalError(status, isRecording, resultPending)) {
            // A dictation was in flight and the engine killed it:
            // the history gains the failed entry (M7c-4), so the
            // attempt is visible instead of vanishing. The session
            // invalidation below makes a repeated error a no-op.
            DictationHistory.recordFailed(this, DictationHistory.SURFACE_IME)
            currentSessionId++
            try {
                cancelRecording()
            } catch (ignored: Throwable) {
            }
        }

        if (status != null && status.startsWith("Error")) {
            resultPending = false
            if (isRecording) {
                AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
                updateRecordButtonUI(false)
            }
        }
        updateUiState()
        if (pendingSwitchBack && status != null && status.startsWith("Error")) {
            pendingSwitchBack = false
            switchToPreviousInputMethodSafe()
        }
        if (status != null && status.startsWith("Error")) abandonPauseAudio()
    }

    private fun updateUiState() {
        val isWaiting = lastStatus.contains("Waiting")
        val isTranscribing = lastStatus.contains("Transcribing") || lastStatus.contains("Processing")
        val isError = lastStatus.startsWith("Error")

        if (!isRecording) {
            if (isError) {
                // lastStatus is the raw engine "Error: ..." string, which
                // ModelStatusText classifies as a problem: the keyboard
                // shows the localised problem line, the raw text goes to
                // the log.
                Log.w(TAG, "Engine reported a problem: $lastStatus")
                statusText = getString(R.string.ime_status_problem)
            } else if (isTranscribing || isWaiting) {
                statusText = getString(R.string.ime_processing)
            } else {
                statusText = getString(R.string.ime_tap_to_record)
            }
            hintText = getString(R.string.ime_tap_to_record)
        }

        recordEnabled = isRecording || !(isTranscribing || isWaiting || isError)
        pushImeState()
    }

    fun onPartialText(text: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        mainHandler.post {
            if (sessionId != currentSessionId || isDestroyed) return@post
            if (isRecording && imeHost != null && text != null && text.trim().isNotEmpty()) {
                partialText = text
                pushImeState()
            }
        }
    }

    private fun clearPartialText() {
        partialText = ""
    }

    private fun cancelCurrentTranscription() {
        currentSessionId++
        lastStatus = "Canceled"
        resultPending = false
        lastRawTranscript = null
        sessionDictationContext = DictationContext.EMPTY
        try {
            cancelRecording()
        } catch (ignored: Throwable) {
        }
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        PostProcessor.cancelAllFor(this)
        abandonPauseAudio()
        updateRecordButtonUI(false)
        statusText = getString(R.string.ime_cancelled)
        hintText = getString(R.string.ime_tap_to_record)
        recordEnabled = true
        pushImeState()
    }

    fun onTextTranscribed(text: String?, sessionId: Int) {
        if (sessionId != currentSessionId) return
        mainHandler.post {
            if (sessionId != currentSessionId || isDestroyed) return@post
            if (text == null || text.trim().isEmpty()) {
                handleEmptyTranscript()
                return@post
            }
            lastRawTranscript = text
            val dictationContext = sessionDictationContext
            val settings = SettingsManager(this)
            if (settings.isPostProcessSwitchedOn()) {
                refineTranscript(text, dictationContext, settings, sessionId)
            } else {
                commitFinalText(text)
            }
        }
    }

    private fun handleEmptyTranscript() {
        resultPending = false
        lastRawTranscript = null
        sessionDictationContext = DictationContext.EMPTY
        updateRecordButtonUI(false)
        statusText = getString(R.string.ime_tap_to_record)
        pushImeState()
        abandonPauseAudio()
        if (pendingSwitchBack) {
            pendingSwitchBack = false
            switchToPreviousInputMethodSafe()
        }
    }

    private fun refineTranscript(
        text: String,
        dictationContext: DictationContext,
        settings: SettingsManager,
        sessionId: Int,
    ) {
        lastStatus = "Processing..."
        statusText = getString(R.string.ime_refining)
        hintText = ""
        pushImeState()

        val processingSessionId = sessionId
        PostProcessor(
            settings, mainHandler,
            { processingSessionId == currentSessionId && !isDestroyed },
            this,
        ).process(text, dictationContext, object : PostProcessor.PostProcessCallback {
            override fun onSuccess(refinedText: String) {
                if (processingSessionId != currentSessionId) return
                val result = if (refinedText.trim().isNotEmpty()) refinedText else text
                commitFinalText(result)
            }

            override fun onError(error: String) {
                if (processingSessionId != currentSessionId) return
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Post-processing failed, delivering raw transcript: $error")
                }
                commitFinalText(text)
            }
        })
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * `snippets` file changed since the last load (a `stat` per call,
     * never a read on the main thread). The dictation being committed
     * right now still expands against the previous cache; an edit made
     * in the Snippets screen is picked up by the next dictation at the
     * latest — the same semantics as the bubble's cache.
     */
    private fun refreshSnippetsAsync() {
        MarkerIo.executor().execute {
            val file = File(filesDir, MarkerStore.SNIPPETS)
            // The mtime is captured BEFORE the load and that is
            // the one kept (B22): re-reading it afterwards could
            // record a newer mtime for content that was never
            // loaded, and that change would never be detected.
            val mtime = file.lastModified()
            if (mtime == mSnippetsLoadedMtime) return@execute
            val loaded = SnippetStore.load(filesDir)
            mSnippets = loaded
            mSnippetsLoadedMtime = mtime
        }
    }

    private fun commitFinalText(textIn: String) {
        // The dictionary already ran inside the engine, right after
        // the deterministic cleanup and before any post-processing
        // (the proximity stage, §8.3): every commit path converges on
        // this method (raw transcript, post-processing success,
        // post-processing error and the post-processing toggle-off
        // retry of the raw transcript), and the text arrives
        // corrected on every one of them.
        var text = textIn
        // Snippets expand exactly once, here, on the final dictated
        // text: expanding after any post-processing — as the bubble's
        // deliverFinalText does — keeps the saved text verbatim, so
        // neither a model nor the corrector ever rewrites an expansion.
        // Partials never pass through here, so they are never expanded.
        // The expansion runs before the trailing space is appended and
        // before the edit-observation window opens, so the learner
        // compares against the text that was actually inserted.
        // flushPendingText re-commits the already-expanded
        // pendingCommitText without re-entering this method, so nothing
        // can expand twice.
        refreshSnippetsAsync()
        text = SnippetExpander.expand(text, mSnippets) ?: text
        resultPending = false
        lastRawTranscript = null
        val replacingSelection = sessionDictationContext.selectedText.isNotEmpty()
        sessionDictationContext = DictationContext.EMPTY

        val committed = if (replacingSelection) text else text + " "
        val ic = currentInputConnection
        if (inputActive && ic != null) {
            commitTranscribedText(ic, committed)
            startEditObservation(text)
        } else {
            parkPendingText(committed)
        }
        abandonPauseAudio()
        updateRecordButtonUI(false)
        statusText = getString(R.string.ime_tap_to_record)
        pushImeState()
        if (pendingSwitchBack) {
            pendingSwitchBack = false
            switchToPreviousInputMethodSafe()
        }
    }

    private fun commitTranscribedText(ic: InputConnection, committed: String) {
        try {
            ic.beginBatchEdit()
            try {
                ic.commitText(committed, 1)

                if (!pendingSwitchBack && File(filesDir, "select_transcription").exists()) {
                    val et = ic.getExtractedText(ExtractedTextRequest(), 0)
                    if (et != null) {
                        val end = et.selectionStart
                        val start = end - committed.length
                        if (start >= 0) ic.setSelection(start, end)
                    }
                }
            } finally {
                ic.endBatchEdit()
            }
        } catch (e: Exception) {
            Log.w(TAG, "commitText failed for final transcript", e)
            parkPendingText(committed)
        }
    }

    /** Parks a finished dictation that could not be delivered
     *  yet, addressed to the app whose editor is current now. */
    private fun parkPendingText(committed: String) {
        pendingCommitText = committed
        pendingCommitTargetPackage = currentInputEditorInfo?.packageName
    }

    private fun flushPendingText() {
        val text = pendingCommitText ?: return
        val target = pendingCommitTargetPackage
        val current = currentInputEditorInfo?.packageName
        if (target != null && current != null && target != current) {
            // The dictation belongs to another app's field; the
            // user has moved on, so it is dropped, never pasted
            // into the app that happens to be focused now.
            Log.w(
                TAG,
                "Dropping pending dictation addressed to $target; current editor is $current",
            )
            pendingCommitText = null
            pendingCommitTargetPackage = null
            return
        }
        val ic = currentInputConnection
        if (ic != null) {
            pendingCommitText = null
            pendingCommitTargetPackage = null
            commitTranscribedText(ic, text)
        }
    }

    fun onAudioLevel(level: Float, sessionId: Int) {
        if (sessionId != currentSessionId) return
        mainHandler.post {
            if (sessionId == currentSessionId && !isDestroyed) {
                imeHost?.audioLevel?.value = level
            }
        }
    }

    fun onAudioLevel(level: Float) {
        onAudioLevel(level, currentSessionId)
    }

    private fun captureDictationContext(): DictationContext {
        try {
            val editorInfo = currentInputEditorInfo
            val appPackage = editorInfo?.packageName ?: ""
            val ic = currentInputConnection ?: return DictationContext.of(appPackage, "", "")
            var before: CharSequence? = null
            var selected: CharSequence? = null
            try {
                before = ic.getTextBeforeCursor(
                    DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0,
                )
            } catch (ignored: RuntimeException) {
            }
            try {
                selected = ic.getSelectedText(0)
            } catch (ignored: RuntimeException) {
            }
            return DictationContext.of(
                appPackage,
                before?.toString() ?: "",
                selected?.toString() ?: "",
            )
        } catch (e: RuntimeException) {
            return DictationContext.EMPTY
        }
    }

    private fun startEditObservation(insertedText: String?) {
        cancelEditObservation()
        if (insertedText == null || insertedText.trim().isEmpty()) return
        val ei = currentInputEditorInfo ?: return
        if (isSensitiveInputType(ei.inputType)) return
        val pkg = ei.packageName ?: ""
        editObservation = CorrectionLearner.ObservationWindow(
            insertedText, pkg, SystemClock.elapsedRealtime(),
        )
    }

    private fun flushEditObservation() {
        mainHandler.removeCallbacks(editDebounceRunnable)
        val window = editObservation
        editObservation = null
        if (window == null) return
        val observed = window.consumeForEvaluation()
        if (observed == null || learningExecutor.isShutdown) return
        val original = window.getOriginalInserted()
        val appContext = applicationContext
        try {
            learningExecutor.execute {
                if (SettingsManager(appContext).isAutoLearnWordsEnabled) {
                    CorrectionLearner(appContext.filesDir)
                        .recordObservation(original, observed)
                }
            }
        } catch (ignored: RuntimeException) {
        }
    }

    private fun cancelEditObservation() {
        mainHandler.removeCallbacks(editDebounceRunnable)
        editObservation?.cancel()
        editObservation = null
    }

    private fun isPauseAudioEnabled(): Boolean {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_PAUSE_AUDIO)
    }

    private fun isAutoStopEnabled(): Boolean {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_AUTO_STOP)
    }

    private fun isStopOnHideEnabled(): Boolean {
        return MarkerFileHelper.exists(this, MarkerFileHelper.MARKER_STOP_ON_HIDE)
    }

    companion object {
        private const val TAG = "OfflineVoiceInput"

        @Volatile
        private var sWindowVisible = false

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }

        @JvmStatic
        fun isWindowVisible(): Boolean {
            return sWindowVisible
        }

        internal fun isSensitiveInputType(inputType: Int): Boolean {
            val inputClass = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            if (inputClass == InputType.TYPE_CLASS_TEXT) {
                return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            }
            if (inputClass == InputType.TYPE_CLASS_NUMBER) {
                return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            }
            return false
        }

        private fun readSurroundingTextSafely(ic: InputConnection): String {
            var before: CharSequence? = null
            var after: CharSequence? = null
            try {
                before = ic.getTextBeforeCursor(
                    DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0,
                )
            } catch (ignored: RuntimeException) {
            }
            try {
                after = ic.getTextAfterCursor(
                    DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH, 0,
                )
            } catch (ignored: RuntimeException) {
            }
            val b = before?.toString() ?: ""
            val a = after?.toString() ?: ""
            return b + a
        }
    }
}
