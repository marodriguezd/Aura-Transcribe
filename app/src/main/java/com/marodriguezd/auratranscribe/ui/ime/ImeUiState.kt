package com.marodriguezd.auratranscribe.ui.ime

/**
 * Immutable snapshot of everything the IME's input view paints — the
 * Compose twin of the field writes `RustInputMethodService` performs
 * today in `updateUiState()`, `updateRecordButtonUI()`,
 * `tintRecordButton()` and `onPartialText()`.
 *
 * Unlike the bubble's state (§11.1: the pill carries no text at all),
 * the IME surface *does* render text by design: the localised status
 * line, the hint, and the live partial transcript inside the dictation
 * card — the keyboard is where the user watches their dictation land.
 * Every string arrives already resolved by the service (`getString`),
 * exactly as the View era resolved them before `setText`: the
 * composition never touches a resource id for text, so the localised
 * status work of PR #115 keeps a single owner.
 */
data class ImeUiState(
    /** Status line (already localised): tap-to-record / listening /
     * processing / refining / the localised problem line. */
    val statusText: String,
    /** Hint under the record circle (already localised); also the
     * record surface's TalkBack description and live-region text. */
    val hintText: String,
    /** A recording session is live: error-tinted circle, cancel shown. */
    val recording: Boolean,
    /** A result is in flight (refining/transcribing): cancel stays
     * visible while not recording. */
    val resultPending: Boolean,
    /** The record surface accepts taps. The View era disables it
     * (alpha 0.5) while transcribing/waiting/error and not recording. */
    val recordEnabled: Boolean,
    /** Live partial transcript; empty hides the dictation card. */
    val partialText: String,
    /** Post-processing ("AI Fix") switch state. */
    val ppChecked: Boolean,
    /** The switch accepts input (it starts disabled until the first
     * async sync lands, as today). */
    val ppEnabled: Boolean,
    /** Mic glyph choice: headset when a Bluetooth mic is routed. */
    val headsetIcon: Boolean,
    /** The register selector's selected chip: one of
     *  [ImeRegisterSelector.REGISTERS], or null when the active
     *  profile is a custom one (no chip is the register then). */
    val register: String?,
) {
    /** One rule, copied from `updateUiState()`: the cancel action is
     * visible exactly while recording or while a result is pending. */
    val cancelVisible: Boolean
        get() = recording || resultPending

    companion object {
        /** The state a freshly created input view paints before the
         * service's first push — mirrors the layout's initial values
         * (status and hint both read `ime_tap_to_record` in XML). */
        val INITIAL = ImeUiState(
            statusText = "",
            hintText = "",
            recording = false,
            resultPending = false,
            recordEnabled = true,
            partialText = "",
            ppChecked = false,
            ppEnabled = false,
            headsetIcon = false,
            register = null,
        )
    }
}

/**
 * The callbacks the keyboard composables invoke — the seam between the
 * composition and the service. Each one is the Compose spelling of a
 * listener the service installs today in `wireKeyboardListeners()` /
 * `wirePostProcessToggle()`:
 *
 * - [onRecordTap] → `recordContainer.setOnClickListener` (`onRecordTapped`)
 * - [onCancel] → `cancelButton` (`cancelCurrentTranscription`)
 * - [onSwitchKeyboard] → `ime_switch_keyboard` (`onSwitchKeyboardTapped`)
 * - [onBackspace] / [onSpace] → the repeat keys' single-fire action
 *   (the repeat itself lives in the composable's press handling, the
 *   twin of `installRepeatKey`'s touch listener)
 * - [onEnter] → `ime_enter` (`sendEnterOrEditorAction`)
 * - [onPpToggle] → the switch's `OnCheckedChangeListener`
 * - [onRegisterSelected] → a register chip's tap (writes the
 *   active prompt profile, the Style screen's own write)
 */
class ImeCallbacks(
    val onRecordTap: () -> Unit,
    val onCancel: () -> Unit,
    val onSwitchKeyboard: () -> Unit,
    val onBackspace: () -> Unit,
    val onSpace: () -> Unit,
    val onEnter: () -> Unit,
    val onPpToggle: (Boolean) -> Unit,
    val onRegisterSelected: (String) -> Unit,
)
