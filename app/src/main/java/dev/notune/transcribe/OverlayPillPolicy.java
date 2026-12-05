package dev.notune.transcribe;

/**
 * Decides what the collapsed floating pill shows, and when a snooze ends.
 *
 * <p>The pill is the one control the user sees while the card is closed, so its
 * glyph has to carry the session state on its own: a spinner while a transcript
 * is being refined, a paste glyph while a finished transcript waits on the
 * clipboard, a warning when Accessibility access is off, and the microphone
 * (or headset) the rest of the time. Wispr Flow's bubble does the same.
 *
 * <p>The decision is deliberately derived from the session state instead of
 * being toggled per code path: no transition (start, stop, delivery, cancel,
 * error, music route, theme reapply) can leave the pill showing a glyph that
 * contradicts the state behind it.
 *
 * <p>Everything here is pure and side-effect free, so the whole table is
 * unit-testable off-device (see {@code OverlayPillPolicyTest}).
 */
final class OverlayPillPolicy {

    /** What the collapsed pill draws. */
    enum Glyph {
        /** Microphone or headset: idle, and while a session is recording. */
        MIC,
        /** Indeterminate spinner: a transcript is being refined after the mic closed. */
        BUSY,
        /** Clipboard: a finished transcript is on the clipboard, one tap pastes it. */
        PASTE,
        /** Warning: Accessibility access is off, so text cannot be inserted. */
        WARNING
    }

    /**
     * How long the hide target keeps the pill off screen before it comes back
     * by itself. A fixed window, like Flow's: "not now" is a pause, never a
     * way to lose the control for the rest of the day.
     */
    static final long SNOOZE_MS = 10L * 60L * 1000L;

    /**
     * Smallest marker value treated as an epoch-millisecond deadline. Anything
     * below it is a marker written before the deadline existed (the old "1"),
     * which still means "snoozed".
     */
    private static final long MIN_DEADLINE_MS = 1_000_000_000_000L;

    private OverlayPillPolicy() {
    }

    /**
     * The glyph the pill draws for the current state.
     *
     * <p>Order matters and is intentional: a result in flight wins over
     * everything (it is the state the user is waiting for), then a running
     * session keeps its microphone, then a transcript waiting for Insert shows
     * the paste glyph, and only then does the missing Accessibility access
     * surface a warning. One glyph at a time keeps the 48 dp control from
     * turning into a status bar.
     *
     * @param recording           a session is capturing audio
     * @param resultPending       the mic closed and the transcript is being
     *                            transcribed/refined
     * @param transcriptWaiting   a finished transcript is waiting for Insert in
     *                            a card that is closed
     * @param accessibilityMissing the Accessibility service is not connected,
     *                            so text can only be copied to the clipboard
     */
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

    /** The value written to the snooze marker when the pill is hidden now. */
    static String snoozeMarker(long nowMs) {
        return Long.toString(nowMs + SNOOZE_MS);
    }

    /**
     * How long the snooze still lasts, read from the {@code floating_snoozed}
     * marker.
     *
     * @return the remaining milliseconds, {@code 0} when the window already
     *     ran out, or {@code -1} when the pill is not snoozed at all
     */
    static long snoozeRemaining(String marker, long nowMs) {
        if (marker == null || marker.isEmpty()) return -1L;
        long deadline;
        try {
            deadline = Long.parseLong(marker.trim());
        } catch (NumberFormatException e) {
            // Unreadable marker: treat it as the legacy "snoozed" value, which
            // means the full window from now, rather than dropping the state.
            return SNOOZE_MS;
        }
        if (deadline < MIN_DEADLINE_MS) {
            // Legacy marker: the pill was snoozed with no deadline to read.
            return SNOOZE_MS;
        }
        long remaining = deadline - nowMs;
        if (remaining <= 0) return 0L;
        // Clamped to the window: a marker edited on disk must not keep the
        // control away for longer than one snooze at a time.
        return Math.min(remaining, SNOOZE_MS);
    }
}
