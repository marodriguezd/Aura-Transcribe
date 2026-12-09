package dev.notune.transcribe;

final class OverlayPillPolicy {
    enum Glyph {
        MIC,

        BUSY,

        PASTE,

        WARNING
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
