package com.marodriguezd.auratranscribe;

/**
 * Which shape the floating bubble takes while a dictation session runs.
 *
 * <p>Adapted from the Wispr Flow reference photos: the recording pill is
 * {@code [X] · waveform · [✓]} either way, and the choice is only about where
 * the live transcript goes while streaming. {@link Mode#COMPACT} is the
 * capsule-first behaviour — the session lives on the three-piece capsule,
 * partials are retained but never forced into view, and a tap on the pill
 * body expands the card to show them. {@link Mode#EXPANDED} was the 1.0.5
 * behaviour — the card opened at the start of a session; it now only
 * names the mode button's card-showing state (see below). The mode never decides whether the engine
 * streams — only real {@code onPartialText} callbacks render live text, so
 * a non-streaming model (Parakeet V3, an imported Whisper, any GGUF without
 * streaming) can never show faked partials in either mode. The final result
 * is delivered through the same 1.0.7 paths in both modes, so compact can
 * never lose it.
 *
 * <p>Persistence is the {@code floating_bubble_mode} marker in
 * {@code filesDir()} ({@code expanded} / {@code compact}), read and written
 * through {@link MarkerFileHelper} like every other overlay setting. An
 * absent, blank or unknown marker means {@link Mode#COMPACT}: the marker
 * is only ever written by the card's mode button (an explicit user
 * choice), while an install that never touched the button has no marker
 * and gets the capsule-first default. That is how existing installs
 * migrate without a marker rewrite: nothing is written on load, the
 * absence itself carries the new default.
 *
 * <p>Since the tap-to-capsule change the stored mode no longer decides
 * where a session starts: every session starts on the capsule in both
 * modes ({@link #opensCardAtSessionStart} is always false), so a stored
 * {@code expanded} can never resurrect the card at session start. What
 * the mode still governs is the mode button itself — its label, and its
 * immediate apply to a running session (switching to expanded opens the
 * card on the partials so far, switching to compact collapses it).
 *
 * <p>Model mapping (first-run chooser, {@code model_choice_parakeet} /
 * {@code model_choice_nemotron}): Nemotron 3.5 Q4_K_M streams live, Parakeet
 * V3 Q4_K_M does not. The mode never overrides that: only real
 * {@code onPartialText} callbacks render live text, so Parakeet sessions
 * show honest states (live waveform while recording, dimmed waveform plus
 * spinner while processing, final text in the card) and never faked
 * partials.
 */
final class OverlayBubbleMode {
    enum Mode {
        EXPANDED,

        COMPACT
    }

    static final String MARKER = MarkerStore.FLOATING_BUBBLE_MODE;
    static final String VALUE_EXPANDED = "expanded";
    static final String VALUE_COMPACT = "compact";

    private OverlayBubbleMode() {
    }

    static Mode parse(String raw) {
        if (raw == null) return Mode.COMPACT;
        if (VALUE_EXPANDED.equals(raw.trim())) return Mode.EXPANDED;
        return Mode.COMPACT;
    }

    static String serialize(Mode mode) {
        return mode == Mode.COMPACT ? VALUE_COMPACT : VALUE_EXPANDED;
    }

    static Mode toggle(Mode mode) {
        return mode == Mode.COMPACT ? Mode.EXPANDED : Mode.COMPACT;
    }

    /**
     * Whether starting a session from the pill opens the card, or stays
     * on the capsule. Never, in either mode: a tap on the idle pill —
     * docked at rest or merely shown — starts dictating on the
     * three-piece capsule, like the Wispr Flow bubble, and the stored
     * mode cannot resurrect the card at session start (a stored
     * {@code expanded} used to do exactly that). The card appears only
     * when the user expands the capsule mid-session (a tap on its body
     * while recording, or the mode button switched to expanded during a
     * session) or when the final text needs review
     * ({@link #opensCardOnFinalText}).
     */
    static boolean opensCardAtSessionStart(Mode mode) {
        return false;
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
     * ({@link #opensCardOnFinalText}); a tap on the capsule while the
     * result is in flight still expands the card on demand.
     */
    static boolean opensCardOnProcessing(Mode mode) {
        return false;
    }

    /**
     * Whether the arrival of the final text opens the card. A transcript
     * that landed in the field ({@link OverlayDelivery.Kind#INSERTED})
     * confirms on the pill itself and never needs the card. A transcript
     * that was copied to the clipboard because accessibility could not
     * insert it ({@link OverlayDelivery.Kind#COPIED}, the no-accessibility
     * case) does not open it either: like the Wispr Flow bubble, the pill
     * returns to standby — the Aura mark plus the copy badge that says a
     * transcript is waiting to be pasted
     * ({@code OverlayPillPolicy.showsRestingPasteBadge}) — and tapping it
     * pastes. Only a transcript that landed nowhere
     * ({@link OverlayDelivery.Kind#FAILED}) opens the card on the final
     * text with its Insert action: that is an error, and it needs the
     * explanation and the manual way out the card provides.
     */
    static boolean opensCardOnFinalText(OverlayDelivery.Kind kind) {
        return kind == OverlayDelivery.Kind.FAILED;
    }
}
