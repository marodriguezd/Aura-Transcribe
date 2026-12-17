package com.marodriguezd.auratranscribe

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.marodriguezd.auratranscribe.ui.ime.ImeCallbacks
import com.marodriguezd.auratranscribe.ui.ime.ImeComposeHost
import com.marodriguezd.auratranscribe.ui.ime.ImeKeyboard
import com.marodriguezd.auratranscribe.ui.ime.ImeUiState
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * P5 spike entry: the seam between `RustInputMethodService` and the
 * Compose input view, plus a demo service that proves the seam
 * compiles and wires against the real `InputMethodService` API.
 *
 * Nothing here touches the production IME: the five §11.5-frozen
 * files are byte-identical, the demo service is **not registered in
 * the manifest** (an unregistered service class is inert), and the
 * production service keeps inflating `ime_layout.xml`. What the spike
 * proves lives in the report
 * (`130-pieza-5-spike.md`, §2); this file is the code half of it.
 */
object ImeComposeSpike {

    /**
     * The snapshot adapter — the Compose twin of the field writes the
     * service performs today. Each parameter is one write site:
     *
     * - [statusText] / [hintText]: `statusView.setText` /
     *   `hintView.setText` in `updateUiState()` and
     *   `updateRecordButtonUI()`, already localised by the service
     *   (the composition never resolves a string resource for text).
     * - [recording] / [resultPending]: the service's own fields, read
     *   by `updateUiState()` for the cancel rule.
     * - [recordEnabled]: `updateUiState()`'s disable rule
     *   (`!isRecording && (isTranscribing || isWaiting || isError)`),
     *   evaluated by the service, pushed as a fact.
     * - [partialText]: `onPartialText`'s painted text ("" hides the
     *   card, as `clearPartialText` does).
     * - [ppChecked] / [ppEnabled]: `syncPostProcessToggle()`'s writes.
     * - [headsetIcon]: `tintRecordButton`'s
     *   `AudioDeviceManager.shouldShowHeadsetIcon` read.
     *
     * The status *classification* (the `lastStatus` string matching in
     * `updateUiState`) stays in the service, as does every string
     * resolution: the adapter only ferries facts, so the parity
     * argument is mechanical — same decisions, new envelope.
     */
    fun uiState(
        statusText: String,
        hintText: String,
        recording: Boolean,
        resultPending: Boolean,
        recordEnabled: Boolean,
        partialText: String,
        ppChecked: Boolean,
        ppEnabled: Boolean,
        headsetIcon: Boolean,
    ): ImeUiState = ImeUiState(
        statusText = statusText,
        hintText = hintText,
        recording = recording,
        resultPending = resultPending,
        recordEnabled = recordEnabled,
        partialText = partialText,
        ppChecked = ppChecked,
        ppEnabled = ppEnabled,
        headsetIcon = headsetIcon,
    )
}

/**
 * The key actions behind a provider seam: everything the keyboard's
 * keys do to the edited field, expressed against
 * `() -> InputConnection?` / `() -> EditorInfo?` providers instead of
 * the service's own getters, so the composition's callbacks and the
 * production listeners share one implementation shape.
 *
 * The three actions are **line-for-line ports** of the production
 * service's private helpers — `sendKey`, `commitSpace` and
 * `sendEnterOrEditorAction` in `RustInputMethodService` — including
 * the enter key's editor-action decision (GO / SEARCH / SEND / NEXT
 * perform the editor action unless `IME_FLAG_NO_ENTER_ACTION` is set;
 * anything else sends a raw ENTER key event). The dictation key,
 * cancel and the PP switch are *not* here: they drive the recording
 * pipeline, not the field, and stay service callbacks (see
 * [ImeCallbacks]).
 */
class ImeKeyActions(
    private val inputConnection: () -> InputConnection?,
    private val editorInfo: () -> EditorInfo?,
    private val switchKeyboard: () -> Unit,
) {
    /** `ime_backspace`'s single fire (the repeat lives in the key). */
    fun backspace() = sendKey(inputConnection(), KeyEvent.KEYCODE_DEL)

    /** `ime_space`'s single fire. */
    fun space() {
        inputConnection()?.commitText(" ", 1)
    }

    /** `ime_enter`: the editor action when the field declares one. */
    fun enterOrEditorAction() {
        val ic = inputConnection() ?: return
        val info = editorInfo()
        if (info == null) {
            sendKey(ic, KeyEvent.KEYCODE_ENTER)
            return
        }
        val imeOptions = info.imeOptions
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction && (
                action == EditorInfo.IME_ACTION_GO ||
                    action == EditorInfo.IME_ACTION_SEARCH ||
                    action == EditorInfo.IME_ACTION_SEND ||
                    action == EditorInfo.IME_ACTION_NEXT
                )
        ) {
            ic.performEditorAction(action)
        } else {
            sendKey(ic, KeyEvent.KEYCODE_ENTER)
        }
    }

    /** `ime_switch_keyboard` when idle (while recording, the service
     * defers the switch until the result lands — that policy stays in
     * the service's `onSwitchKeyboardTapped`, behind this provider). */
    fun switchKeyboard() = switchKeyboard.invoke()

    companion object {
        /** The production `sendKey`: a down/up key-event pair. */
        fun sendKey(ic: InputConnection?, keyCode: Int) {
            if (ic == null) return
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }
}

/**
 * The demo service: an `InputMethodService` whose `onCreateInputView`
 * returns the Compose host's view. **Not registered in the manifest**
 * — it exists so the spike's claims are compiled code against the
 * real framework class, not prose:
 *
 * - (a) `onCreateInputView` builds the host with the night-wrapped
 *   context (the context `buildInputView` inflates with today),
 *   creates it, sets the content and returns `host.view`.
 * - (b) the key callbacks run the real [ImeKeyActions] against
 *   `currentInputConnection` / `currentInputEditorInfo`.
 * - (c) the record tap flips a demo recording flag through the same
 *   `pushState` path the production service will use, so the record
 *   surface's state rendering (halo gate, error disc, cancel rule)
 *   is exercised end to end. The real recording pipeline — natives,
 *   session ids, post-processing — is *not* duplicated here; it
 *   stays in the production service, behind the same callbacks.
 * - (d) lifecycle: a re-created input view disposes the previous
 *   host before building its replacement (the theme-change path);
 *   `onWindowShown`/`onWindowHidden` push the window-visible flow;
 *   `onFinishInputView` deliberately does nothing (the view is not
 *   detached there); `onDestroy` disposes the host.
 */
class ImeComposeSpikeService : InputMethodService() {

    private var host: ImeComposeHost? = null
    private var demoRecording = false

    override fun onCreateInputView(): View {
        val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
        val dark = ThemePrefs.isNight(night)

        // A re-created input view replaces the old host wholesale:
        // dispose first, or the old registry and store leak.
        host?.dispose()

        val actions = ImeKeyActions(
            inputConnection = { currentInputConnection },
            editorInfo = { currentInputEditorInfo },
            switchKeyboard = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    switchToPreviousInputMethod()
                }
            },
        )
        val h = ImeComposeHost(night)
        val callbacks = ImeCallbacks(
            onRecordTap = {
                demoRecording = !demoRecording
                h.pushState(demoState())
            },
            onCancel = {
                demoRecording = false
                h.pushState(demoState())
            },
            onSwitchKeyboard = actions::switchKeyboard,
            onBackspace = actions::backspace,
            onSpace = actions::space,
            onEnter = actions::enterOrEditorAction,
            onPpToggle = { checked ->
                h.pushState(demoState().copy(ppChecked = checked))
            },
        )
        h.darkTheme.value = dark
        h.create()
        h.setContent {
            val state by h.uiState.collectAsState()
            val level by h.audioLevel.collectAsState()
            val visible by h.windowVisible.collectAsState()
            val darkTheme by h.darkTheme.collectAsState()
            AuraTheme(darkTheme = darkTheme) {
                ImeKeyboard(
                    state = state,
                    audioLevel = level,
                    windowVisible = visible,
                    callbacks = callbacks,
                )
            }
        }
        h.pushState(demoState())
        host = h
        return h.view
    }

    override fun onWindowShown() {
        super.onWindowShown()
        host?.windowVisible?.value = true
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        host?.windowVisible?.value = false
    }

    override fun onDestroy() {
        host?.dispose()
        host = null
        super.onDestroy()
    }

    /** The demo's own state source: tap-to-record at rest, listening
     * while the demo flag is set. Production pushes come from the
     * real service's write sites via [ImeComposeSpike.uiState]. */
    private fun demoState(): ImeUiState = ImeComposeSpike.uiState(
        statusText = getString(
            if (demoRecording) R.string.ime_listening else R.string.ime_tap_to_record,
        ),
        hintText = getString(
            if (demoRecording) R.string.ime_tap_to_stop else R.string.ime_tap_to_record,
        ),
        recording = demoRecording,
        resultPending = false,
        recordEnabled = true,
        partialText = "",
        ppChecked = false,
        ppEnabled = true,
        headsetIcon = false,
    )

    private companion object {
        const val TAG = "ImeComposeSpike"

        init {
            Log.d(TAG, "spike service loaded (unregistered demo)")
        }
    }
}
