package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DictationSessionLimitTest {

    @Test
    public void theCapIsFiveMinutes() {
        assertEquals(300_000L, DictationSessionLimit.LIMIT_MS);
    }

    @Test
    public void theWarningComesOneMinuteBeforeTheCap() {
        assertEquals(240_000L, DictationSessionLimit.WARNING_AT_MS);
        assertEquals(60_000L, DictationSessionLimit.WARNING_LEAD_MS);
    }

    @Test
    public void theWarningOwnsTheLastMinute() {
        assertFalse(DictationSessionLimit.shouldWarn(0L));
        assertFalse(DictationSessionLimit.shouldWarn(239_999L));
        assertTrue(DictationSessionLimit.shouldWarn(240_000L));
        assertTrue(DictationSessionLimit.shouldWarn(299_999L));
    }

    @Test
    public void theCapStopsTheSession() {
        assertFalse(DictationSessionLimit.shouldStop(299_999L));
        assertTrue(DictationSessionLimit.shouldStop(300_000L));
        assertTrue(DictationSessionLimit.shouldStop(330_000L));
    }

    @Test
    public void warningAndStopNeverOverlap() {
        assertFalse(DictationSessionLimit.shouldStop(DictationSessionLimit.WARNING_AT_MS));
        assertFalse(DictationSessionLimit.shouldWarn(DictationSessionLimit.LIMIT_MS));
    }
}
