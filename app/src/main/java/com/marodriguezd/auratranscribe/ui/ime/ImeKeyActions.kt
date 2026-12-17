package com.marodriguezd.auratranscribe.ui.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * The key actions behind a provider seam: everything the keyboard's
 * keys do to the edited field, expressed against
 * `() -> InputConnection?` / `() -> EditorInfo?` providers instead of
 * the service's own getters, so the composition's callbacks and the
 * service share one implementation.
 *
 * The three actions are **line-for-line ports** of the View-era
 * service's private helpers — `sendKey`, `commitSpace` and
 * `sendEnterOrEditorAction` in the old `RustInputMethodService` —
 * including the enter key's editor-action decision (GO / SEARCH /
 * SEND / NEXT perform the editor action unless
 * `IME_FLAG_NO_ENTER_ACTION` is set; anything else sends a raw ENTER
 * key event). The dictation key, cancel and the PP switch are *not*
 * here: they drive the recording pipeline, not the field, and stay
 * service callbacks (see [ImeCallbacks]).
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
