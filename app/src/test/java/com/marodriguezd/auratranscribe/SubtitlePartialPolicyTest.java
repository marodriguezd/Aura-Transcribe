package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SubtitlePartialPolicyTest {

    @Test
    public void aFreeTranslatorPastTheDebounceTranslatesNow() {
        assertEquals(SubtitlePartialPolicy.Action.TRANSLATE,
                SubtitlePartialPolicy.decide(false, SubtitlePartialPolicy.DEBOUNCE_MS));
    }

    @Test
    public void aFreeTranslatorInsideTheDebounceDefers() {
        assertEquals(SubtitlePartialPolicy.Action.DEFER,
                SubtitlePartialPolicy.decide(false, 0L));
        assertEquals(SubtitlePartialPolicy.Action.DEFER,
                SubtitlePartialPolicy.decide(false, SubtitlePartialPolicy.DEBOUNCE_MS - 1L));
    }

    @Test
    public void aBusyTranslatorWaitsEvenPastTheDebounce() {
        assertEquals(SubtitlePartialPolicy.Action.WAIT,
                SubtitlePartialPolicy.decide(true, SubtitlePartialPolicy.DEBOUNCE_MS * 2L));
    }

    @Test
    public void deferDelayIsWhatIsLeftOfTheDebounce() {
        assertEquals(260L, SubtitlePartialPolicy.deferDelayMs(120L));
        assertEquals(SubtitlePartialPolicy.DEBOUNCE_MS, SubtitlePartialPolicy.deferDelayMs(0L));
    }
}
