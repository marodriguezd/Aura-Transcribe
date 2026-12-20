package com.marodriguezd.auratranscribe

/**
 * Which shape the floating bubble takes while a dictation session runs.
 *
 * Adapted from the Wispr Flow reference photos: the recording pill is
 * `[X] · waveform · [✓]` either way, and the choice is only about where
 * the live transcript goes while streaming. [Mode.COMPACT] is the
 * capsule-first behaviour — the session lives on the three-piece capsule,
 * partials are retained but never forced into view, and a tap on the pill
 * body expands the card to show them. [Mode.EXPANDED] was the 1.0.5
 * behaviour — the card opened at the start of a session; it now only
 * names the mode button's card-showing state (see below). The mode never decides whether the engine
 * streams — only real `onPartialText` callbacks render live text, so
 * a non-streaming model (Parakeet V3, an imported Whisper, any GGUF without
 * streaming) can never show faked partials in either mode. The final result
 * is delivered through the same 1.0.7 paths in both modes, so compact can
 * never lose it.
 *
 * Persistence is the `floating_bubble_mode` marker in
 * `filesDir()` (`expanded` / `compact`), read and written
 * through [MarkerFileHelper] like every other overlay setting. An
 * absent, blank or unknown marker means [Mode.COMPACT]: the marker
 * is only ever written by the card's mode button (an explicit user
 * choice), while an install that never touched the button has no marker
 * and gets the capsule-first default. That is how existing installs
 * migrate without a marker rewrite: nothing is written on load, the
 * absence itself carries the new default.
 *
 * Since the tap-to-capsule change the stored mode no longer decides
 * where a session starts: every session starts on the capsule in both
 * modes ([opensCardAtSessionStart] is always false), so a stored
 * `expanded` can never resurrect the card at session start. What
 * the mode still governs is the mode button itself — its label, and its
 * immediate apply to a running session (switching to expanded opens the
 * card on the partials so far, switching to compact collapses it).
 *
 * Model mapping (first-run chooser, `model_choice_nano` /
 * `model_choice_nemotron`): Nemotron 3.5 Q4_K_M streams live, Cohere
 * Transcribe 2 Nano Q8_0 does not. The mode never overrides that: only real
 * `onPartialText` callbacks render live text, so Nano sessions
 * show honest states (live waveform while recording, dimmed waveform plus
 * spinner while processing, final text in the card) and never faked
 * partials.
 */
object OverlayBubbleMode {
    enum class Mode {
        EXPANDED,

        COMPACT
    }

    const val MARKER: String = MarkerStore.FLOATING_BUBBLE_MODE
    const val VALUE_EXPANDED: String = "expanded"
    const val VALUE_COMPACT: String = "compact"

    @JvmStatic
    fun parse(raw: String?): Mode {
        if (raw == null) return Mode.COMPACT
        if (VALUE_EXPANDED == raw.trim()) return Mode.EXPANDED
        return Mode.COMPACT
    }

    @JvmStatic
    fun serialize(mode: Mode): String {
        return if (mode == Mode.COMPACT) VALUE_COMPACT else VALUE_EXPANDED
    }

    @JvmStatic
    fun toggle(mode: Mode): Mode {
        return if (mode == Mode.COMPACT) Mode.EXPANDED else Mode.COMPACT
    }

    /**
     * Whether starting a session from the pill opens the card, or stays
     * on the capsule. Never, in either mode: a tap on the idle pill —
     * docked at rest or merely shown — starts dictating on the
     * three-piece capsule, like the Wispr Flow bubble, and the stored
     * mode cannot resurrect the card at session start (a stored
     * `expanded` used to do exactly that). The card appears only
     * when the user expands the capsule mid-session (a tap on its body
     * while recording, or the mode button switched to expanded during a
     * session) or when the final text needs review
     * ([opensCardOnFinalText]).
     */
    @JvmStatic
    fun opensCardAtSessionStart(mode: Mode): Boolean {
        return false
    }

    /**
     * Whether stopping a session opens the card on the processing spinner.
     * Never, in either mode: like the Wispr Flow capsule in photo _8, the
     * processing state lives on the capsule itself — dimmed waveform plus
     * the spinner in the right circle, with [X] cancelling the result in
     * flight — so the card stays out of the way until there is a result.
     * In expanded mode the card is already open by then, so this only ever
     * governs the capsule-first flow. The card's first appearance after a
     * stop is the final text itself, when it needs review
     * ([opensCardOnFinalText]); a tap on the capsule while the
     * result is in flight still expands the card on demand.
     */
    @JvmStatic
    fun opensCardOnProcessing(mode: Mode): Boolean {
        return false
    }

    /**
     * Whether the arrival of the final text opens the card. A transcript
     * that landed in the field ([OverlayDelivery.Kind.INSERTED])
     * confirms on the pill itself and never needs the card. A transcript
     * that was copied to the clipboard because accessibility could not
     * insert it ([OverlayDelivery.Kind.COPIED], the no-accessibility
     * case) does not open it either: like the Wispr Flow bubble, the pill
     * returns to standby — the Aura mark plus the copy badge that says a
     * transcript is waiting to be pasted
     * (`OverlayPillPolicy.showsRestingPasteBadge`) — and tapping it
     * pastes. Only a transcript that landed nowhere
     * ([OverlayDelivery.Kind.FAILED]) opens the card on the final
     * text with its Insert action: that is an error, and it needs the
     * explanation and the manual way out the card provides.
     */
    @JvmStatic
    fun opensCardOnFinalText(kind: OverlayDelivery.Kind): Boolean {
        return kind == OverlayDelivery.Kind.FAILED
    }
}
