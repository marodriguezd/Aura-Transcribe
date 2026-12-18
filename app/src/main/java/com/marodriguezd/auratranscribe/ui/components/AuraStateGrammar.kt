package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The working states a dictation surface presents. The raw engine
 * status never reaches the UI (AGENTS.md §9/§11.5: it is classified
 * and localised upstream); these are the four presentation states
 * the visual phase's grammar speaks about. The surfaces' own state
 * snapshots (the IME's `ImeUiState`, the bubble's card state) map
 * onto them in their own passes — this enum is presentation, not
 * pipeline.
 */
enum class AuraWorkState {
    /** Ready: «Listo». Nothing in flight. */
    READY,

    /** The microphone is live: «Grabando». */
    RECORDING,

    /** A result is in flight (transcribing / refining): the
     * discrete state DV-4 singled out — it must enter and leave
     * without disturbing the fixed targets. */
    REFINING,

    /** The surface hit a problem it shows in place (the amber
     * register of DV-6.1's failure card). */
    ERROR,
}

/** Which colour role a state's word and signal wear. */
enum class AuraStateAccent {
    /** The scheme's quiet on-surface variant (rest). */
    QUIET,

    /** Primary green #A5D48B (recording). */
    PRIMARY,

    /** Secondary mint #85D7AE (refining). */
    SECONDARY,

    /** Tertiary amber #FFB86A (the problem register). */
    TERTIARY,
}

/** Which type register a state's word is set in (DV-3). */
enum class AuraStateWordRegister {
    /** The quiet register: the word is a label. */
    QUIET,

    /** The protagonist register (`AuraT3Type.StateWord`): the
     * word is the largest type on the surface. */
    PROTAGONIST,
}

/**
 * What a state shows, as pure data: which of the two fixed action
 * slots are filled and how the word is presented. The slots
 * themselves never appear or disappear — [AuraStateGeometry]
 * reserves both in every state, filled or empty — so a state
 * change can swap slot *content* but can never move a target.
 */
data class AuraStatePresentation(
    val showsCancel: Boolean,
    val showsConfirm: Boolean,
    val accent: AuraStateAccent,
    val wordRegister: AuraStateWordRegister,
)

/**
 * The fixed geometry of a working-state panel. These numbers are
 * the contract's load-bearing part: the action slots are the
 * AGENTS.md §12 minimum touch target (48 dp) and the panel's
 * minimum height fits the protagonist word register, so neither
 * depends on the state being presented.
 */
object AuraStateGeometry {

    /** Width and height of each fixed action slot (cancel,
     * confirm): the 48 dp minimum touch target. */
    val ActionSlot: Dp = 48.dp

    /** The panel never shrinks below the protagonist word's line. */
    val PanelMinHeight: Dp = 56.dp

    /** Vertical gap between the state word and the signal under it. */
    val WordSignalSpacing: Dp = 8.dp
}

/**
 * The DV-4 discrete-state grammar (decided 2026-12-18: «M3 · La
 * voz mueve»), as the mapping the panels consume:
 *
 * 1. **Geometry is fixed.** Cancel (leading) and confirm
 *    (trailing) live in [AuraStateGeometry.ActionSlot] slots that
 *    are reserved in *every* state. A state fills a slot or leaves
 *    it empty; the slot never collapses, so the X and the check
 *    are always exactly where the user's finger learned them.
 * 2. **State changes are cuts.** A discrete state (above all
 *    REFINING) enters and leaves by swapping content in place —
 *    word, accent, slot fill. Nothing translates, scales or
 *    springs: the only continuously animated element on the
 *    surface is the voice signal itself, which is data, not
 *    chrome (DV-4).
 * 3. **The word follows T3.** At rest the word is a quiet label;
 *    in every working state it takes the protagonist register —
 *    including REFINING, so a long refinement holds the stage
 *    instead of leaving a spinner-shaped hole, and ERROR, whose
 *    amber accent is the house's problem register.
 * 4. **Cancel outlives confirm.** While a result is in flight the
 *    user can still cancel (the IME's existing rule: cancel is
 *    visible while recording *or* while a result is pending), but
 *    there is nothing to confirm until the result lands — the
 *    confirm slot stands empty, at its fixed place, waiting.
 *
 * Pure and JVM-tested (`AuraStateGrammarTest`); the composable
 * that paints it is [AuraStatePanel].
 */
object AuraStateGrammar {

    fun presentation(state: AuraWorkState): AuraStatePresentation = when (state) {
        AuraWorkState.READY -> AuraStatePresentation(
            showsCancel = false,
            showsConfirm = false,
            accent = AuraStateAccent.QUIET,
            wordRegister = AuraStateWordRegister.QUIET,
        )
        AuraWorkState.RECORDING -> AuraStatePresentation(
            showsCancel = true,
            showsConfirm = true,
            accent = AuraStateAccent.PRIMARY,
            wordRegister = AuraStateWordRegister.PROTAGONIST,
        )
        AuraWorkState.REFINING -> AuraStatePresentation(
            showsCancel = true,
            showsConfirm = false,
            accent = AuraStateAccent.SECONDARY,
            wordRegister = AuraStateWordRegister.PROTAGONIST,
        )
        AuraWorkState.ERROR -> AuraStatePresentation(
            showsCancel = true,
            showsConfirm = false,
            accent = AuraStateAccent.TERTIARY,
            wordRegister = AuraStateWordRegister.PROTAGONIST,
        )
    }
}
