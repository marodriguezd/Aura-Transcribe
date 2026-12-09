package dev.notune.transcribe;

/**
 * Which shape the floating bubble takes while a dictation session runs.
 *
 * <p>Adapted from the Wispr Flow reference photos: the recording pill is
 * {@code [X] · waveform · [✓]} either way, and the choice is only about where
 * the live transcript goes while streaming. {@link Mode#EXPANDED} is the
 * 1.0.5 behaviour — the card opens at the start of a session and partials
 * render in its body as they arrive. {@link Mode#COMPACT} keeps the session
 * on the pill for fluency: partials are retained but never forced into view,
 * and a tap on the pill body expands the card to show them. The mode never
 * decides whether the engine streams — only real {@code onPartialText}
 * callbacks render live text, so a non-streaming model (Parakeet V3, an
 * imported Whisper, any GGUF without streaming) can never show faked
 * partials in either mode. The final result is delivered through the same
 * 1.0.7 paths in both modes, so compact can never lose it.
 *
 * <p>Persistence is the {@code floating_bubble_mode} marker in
 * {@code filesDir()} ({@code expanded} / {@code compact}), read and written
 * through {@link MarkerFileHelper} like every other overlay setting. An
 * absent, blank or unknown marker means {@link Mode#EXPANDED}.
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
        if (raw == null) return Mode.EXPANDED;
        if (VALUE_COMPACT.equals(raw.trim())) return Mode.COMPACT;
        return Mode.EXPANDED;
    }

    static String serialize(Mode mode) {
        return mode == Mode.COMPACT ? VALUE_COMPACT : VALUE_EXPANDED;
    }

    static Mode toggle(Mode mode) {
        return mode == Mode.COMPACT ? Mode.EXPANDED : Mode.COMPACT;
    }

    /**
     * Whether starting a session from the resting pill opens the card, or
     * stays on the pill. Expanded is the default: the card is where the live
     * transcript lives, and a streaming session shows it from the first word.
     */
    static boolean opensCardAtSessionStart(Mode mode) {
        return mode == Mode.EXPANDED;
    }

    /**
     * Whether stopping a session opens the card on the processing spinner.
     * Always true, in both modes (Wispr reference spec §4.1/§4.2): the
     * compact pill records without the card, but once the user stops — ✓,
     * header stop, auto-stop or the 5-minute cap — the card opens on the
     * spinner and then on the final text, so the result in flight is always
     * visible and cancellable. A no-op when the card is already open.
     */
    static boolean opensCardOnProcessing(Mode mode) {
        return true;
    }
}
