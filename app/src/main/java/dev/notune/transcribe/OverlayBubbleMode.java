package dev.notune.transcribe;

/**
 * Which shape the floating bubble takes while a dictation session runs.
 *
 * <p>Adapted from the Wispr Flow reference photos: the recording pill is
 * {@code [X] · waveform · [✓]} either way, and the choice is only about where
 * the live transcript goes while streaming. {@link Mode#COMPACT} is the
 * capsule-first behaviour — the session lives on the three-piece capsule,
 * partials are retained but never forced into view, and a tap on the pill
 * body expands the card to show them. {@link Mode#EXPANDED} is the 1.0.5
 * behaviour — the card opens at the start of a session and partials render
 * in its body as they arrive. The mode never decides whether the engine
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
 * choice), so a stored {@code expanded} is always a deliberate opt-in to
 * the card-first flow and is respected as-is, while an install that never
 * touched the button has no marker and gets the capsule-first default.
 * That is how existing installs migrate without a marker rewrite: nothing
 * is written on load, the absence itself carries the new default.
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

    static final String MARKER = "floating_bubble_mode";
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
     * Whether starting a session from the resting pill opens the card, or
     * stays on the capsule. Only the explicit expanded choice opens the
     * card: capsule-first is the default, so a session starts on the
     * three-piece capsule and the card appears only when the user expands
     * it or the final text needs review ({@link #opensCardOnFinalText}).
     */
    static boolean opensCardAtSessionStart(Mode mode) {
        return mode == Mode.EXPANDED;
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
     * confirms on the pill itself and never needs the card. Anything else
     * — copied to the clipboard because accessibility could not insert it
     * (the no-accessibility case), or failed to land anywhere — needs
     * review, so the card opens on the final text with its Insert action.
     */
    static boolean opensCardOnFinalText(OverlayDelivery.Kind kind) {
        return kind != OverlayDelivery.Kind.INSERTED;
    }
}
