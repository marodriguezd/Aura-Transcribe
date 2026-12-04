package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link DictationSessionLimit}: the floating service
 * schedules its warning and its auto-submit from these thresholds, so the
 * boundaries are the contract.
 */
public class DictationSessionLimitTest {

    @Test
    public void testTheCapIsFiveMinutes() {
        assertEquals(5L * 60L * 1000L, DictationSessionLimit.LIMIT_MS);
    }

    @Test
    public void testTheWarningComesOneMinuteBeforeTheCap() {
        assertEquals(DictationSessionLimit.LIMIT_MS - 60_000L,
                DictationSessionLimit.WARNING_AT_MS);
        assertTrue(DictationSessionLimit.WARNING_LEAD_MS >= 30_000L);
        assertTrue(DictationSessionLimit.WARNING_LEAD_MS <= 120_000L);
    }

    @Test
    public void testNoWarningBeforeTheLastMinute() {
        assertFalse(DictationSessionLimit.shouldWarn(0L));
        assertFalse(DictationSessionLimit.shouldWarn(
                DictationSessionLimit.WARNING_AT_MS - 1L));
    }

    @Test
    public void testWarningStartsExactlyAtTheThreshold() {
        assertTrue(DictationSessionLimit.shouldWarn(
                DictationSessionLimit.WARNING_AT_MS));
        assertTrue(DictationSessionLimit.shouldWarn(
                DictationSessionLimit.LIMIT_MS - 1L));
    }

    @Test
    public void testTheCapStopsTheSession() {
        assertFalse(DictationSessionLimit.shouldStop(
                DictationSessionLimit.LIMIT_MS - 1L));
        assertTrue(DictationSessionLimit.shouldStop(
                DictationSessionLimit.LIMIT_MS));
        assertTrue(DictationSessionLimit.shouldStop(
                DictationSessionLimit.LIMIT_MS + 30_000L));
    }

    @Test
    public void testWarningAndStopNeverOverlap() {
        // Exactly one of the two applies at each boundary: the warning owns the
        // last minute, the cap owns the moment the session is submitted, and
        // the two runnables never fight over the same header line.
        assertTrue(DictationSessionLimit.shouldWarn(
                DictationSessionLimit.WARNING_AT_MS));
        assertFalse(DictationSessionLimit.shouldStop(
                DictationSessionLimit.WARNING_AT_MS));
        assertFalse(DictationSessionLimit.shouldWarn(
                DictationSessionLimit.LIMIT_MS));
        assertTrue(DictationSessionLimit.shouldStop(
                DictationSessionLimit.LIMIT_MS));
    }
}
