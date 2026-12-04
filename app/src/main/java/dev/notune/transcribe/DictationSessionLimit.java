package dev.notune.transcribe;

/**
 * Ceiling for a single floating dictation.
 *
 * <p>Dictation tools cap a session at five minutes and hand the text off when
 * the cap is reached: the microphone, the foreground service and the ASR
 * engine would otherwise stay busy for as long as the pill is listening,
 * including when the user walked away with the screen off. The last minute is
 * announced first, so a long dictation never ends without warning.
 *
 * <p>Pure and side-effect free: every threshold is unit-tested off-device (see
 * {@code DictationSessionLimitTest}).
 */
final class DictationSessionLimit {

    /** Longest a single dictation may run before the text is submitted. */
    static final long LIMIT_MS = 5L * 60L * 1000L;

    /** How long before {@link #LIMIT_MS} the header announces the last minute. */
    static final long WARNING_LEAD_MS = 60L * 1000L;

    /** Elapsed time at which the last-minute warning belongs on screen. */
    static final long WARNING_AT_MS = LIMIT_MS - WARNING_LEAD_MS;

    private DictationSessionLimit() {
    }

    /** Whether a session this old should show the last-minute warning. */
    static boolean shouldWarn(long elapsedMs) {
        return elapsedMs >= WARNING_AT_MS && elapsedMs < LIMIT_MS;
    }

    /** Whether a session this old is at the cap and has to be submitted. */
    static boolean shouldStop(long elapsedMs) {
        return elapsedMs >= LIMIT_MS;
    }
}
