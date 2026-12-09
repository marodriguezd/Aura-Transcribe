package dev.notune.transcribe;

final class OverlayPillPolicy {
    enum Glyph {
        MIC,

        BUSY,

        PASTE,

        WARNING,

        MARK
    }

    static final long SNOOZE_MS = 10L * 60L * 1000L;
    private static final long MIN_DEADLINE_MS = 1_000_000_000_000L;

    private OverlayPillPolicy() {
    }

    static Glyph glyph(boolean recording,
                       boolean resultPending,
                       boolean transcriptWaiting,
                       boolean accessibilityMissing) {
        if (resultPending) return Glyph.BUSY;
        if (recording) return Glyph.MIC;
        if (transcriptWaiting) return Glyph.PASTE;
        if (accessibilityMissing) return Glyph.WARNING;
        return Glyph.MIC;
    }

    /**
     * What the resting (docked, idle) pill draws. Rest is the brand
     * surface, not a state surface: the Aura mark ({@link Glyph#MARK})
     * owns it, the way the Wispr Flow resting bubble carries its own
     * brand glyph. The live waveform belongs to active states only, and a
     * missing accessibility service no longer replaces the glyph with a
     * warning — it becomes a corner badge instead
     * ({@link #showsRestingBadge}), while the full warning still shows in
     * the card when the user taps the bubble. The one exception is a
     * transcript waiting on the clipboard: something is waiting for the
     * user, so the paste glyph keeps the pill until it is handled.
     */
    static Glyph restingGlyph(boolean transcriptWaiting) {
        return transcriptWaiting ? Glyph.PASTE : Glyph.MARK;
    }

    /** The resting warning badge: shown exactly when the mark is on the
     * resting pill and the accessibility service is missing, so the
     * warning is present without evicting the brand glyph. */
    static boolean showsRestingBadge(boolean accessibilityMissing,
                                     boolean transcriptWaiting) {
        return accessibilityMissing && !transcriptWaiting;
    }

    /**
     * Which of the pill's two surfaces is on screen. The pill has exactly
     * two looks: the active capsule row while a session runs (recording
     * or a result in flight) or while the card is open, and the resting
     * square at every other time. Idleness — not the docked/resting flag
     * — decides, because the resting flag only arrives seconds after the
     * pill goes idle (inactivity timer) or never on some paths (service
     * start, theme re-inflation, snooze return): while it was missing,
     * the idle pill wore the active row, which is pixel-for-pixel the
     * pre-capsule-first resting bubble, and the bubble flipped between
     * the two looks. With this rule the idle pill is always the square,
     * from the first frame and on every return path.
     */
    static boolean restingSurface(boolean recording, boolean resultPending,
                                  boolean panelOpen) {
        return !recording && !resultPending && !panelOpen;
    }

    static boolean showsCancel(boolean recording, boolean resultPending) {
        return recording || resultPending;
    }

    static boolean showsConfirm(boolean recording, boolean resultPending) {
        return recording && !resultPending;
    }

    /** What the right-hand circle of the three-piece capsule shows. */
    enum RightCircle {
        HIDDEN,

        CONFIRM,

        SPINNER
    }

    /** The right circle is the confirm [✓] while recording, and the
     * processing spinner in the same spot while the result is in flight
     * (Wispr photo _8: the spinner takes the confirm's place, so the
     * capsule keeps its symmetry); otherwise the circle is hidden and the
     * capsule is just the centre pill. */
    static RightCircle rightCircle(boolean recording, boolean resultPending) {
        if (resultPending) return RightCircle.SPINNER;
        if (recording) return RightCircle.CONFIRM;
        return RightCircle.HIDDEN;
    }

    static String snoozeMarker(long nowMs) {
        return Long.toString(nowMs + SNOOZE_MS);
    }

    static long snoozeRemaining(String marker, long nowMs) {
        if (marker == null || marker.isEmpty()) return -1L;
        long deadline;
        try {
            deadline = Long.parseLong(marker.trim());
        } catch (NumberFormatException e) {
            return SNOOZE_MS;
        }
        if (deadline < MIN_DEADLINE_MS) return SNOOZE_MS;
        long remaining = deadline - nowMs;
        if (remaining <= 0) return 0L;

        return Math.min(remaining, SNOOZE_MS);
    }
}
