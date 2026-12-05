package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayScopePolicyTest {

    @Test
    public void showsOnlyInAFocusedFieldWhenTheScopeIsOn() {
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, false, true));
        assertFalse(OverlayScopePolicy.shouldShow(true, true, true, false, false));
    }

    @Test
    public void theScopeOffAlwaysShows() {
        assertTrue(OverlayScopePolicy.shouldShow(false, true, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(false, true, true, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(false, false, true, false, false));
    }

    @Test
    public void missingAccessibilityAlwaysShows() {
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, false, true));
    }

    @Test
    public void staysHiddenUntilAFieldIsSeen() {
        assertFalse(OverlayScopePolicy.shouldShow(true, true, false, false, false));
        assertFalse(OverlayScopePolicy.shouldShow(true, true, false, false, true));
    }

    @Test
    public void anActiveSessionAlwaysShows() {
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, true));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, true, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, true, false, true, false));
    }

    @Test
    public void snoozeHidesOnlyAnIdlePill() {
        assertTrue(OverlayScopePolicy.shouldHideForSnooze(true, false));
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(true, true));
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(false, false));
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(false, true));
    }

    @Test
    public void theHideDelayToleratesARecreatedField() {
        assertTrue(OverlayScopePolicy.HIDE_DELAY_MS >= 250L);
        assertTrue(OverlayScopePolicy.HIDE_DELAY_MS <= 1_000L);
    }
}
