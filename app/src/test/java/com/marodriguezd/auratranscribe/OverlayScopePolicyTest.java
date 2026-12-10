package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayScopePolicyTest {

    // shouldShow(scopeEnabled, accessibilityReady, keyboardSignalAvailable,
    //            stateKnown, sessionActive, transcriptWaiting,
    //            textFieldFocused, keyboardVisible)

    @Test
    public void showsOnlyInAFocusedFieldWhenTheScopeIsOn() {
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, false, false, true, false));
        assertFalse(OverlayScopePolicy.shouldShow(true, true, true, true, false, false, false, false));
    }

    @Test
    public void aVisibleKeyboardCountsAsAFieldWithAccessibility() {
        // A field that reports its focus only after the keyboard (or
        // never) is still a field: the keyboard gives it away.
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, false, false, false, true));
    }

    @Test
    public void theScopeOffAlwaysShows() {
        assertTrue(OverlayScopePolicy.shouldShow(false, true, true, false, false, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(false, true, true, true, false, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(false, false, true, true, false, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(false, false, false, false, false, false, false, false));
    }

    @Test
    public void withoutAccessibilityTheKeyboardIsTheFieldSignal() {
        // No focus events exist without the service: the bubble follows
        // the keyboard — up over the field being typed into, aside when
        // it closes. This is Miguel's phone: accessibility off.
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, true, false, false, false, true));
        assertFalse(OverlayScopePolicy.shouldShow(true, false, true, true, false, false, false, false));
        // The accessibility focus state is meaningless in this branch.
        assertFalse(OverlayScopePolicy.shouldShow(true, false, true, true, false, false, true, false));
        assertFalse(OverlayScopePolicy.shouldShow(true, false, true, false, false, false, false, false));
    }

    @Test
    public void withoutAnySignalTheBubbleStaysReachable() {
        // API 26–29 without accessibility: no focus events and no IME
        // insets signal on the overlay window, so the scope cannot know
        // — the bubble stays on screen instead of making dictation
        // unreachable.
        assertTrue(OverlayScopePolicy.shouldShow(true, false, false, true, false, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, false, false, false, false, false, false));
    }

    @Test
    public void staysHiddenUntilAFieldIsSeen() {
        assertFalse(OverlayScopePolicy.shouldShow(true, true, true, false, false, false, false, false));
        assertFalse(OverlayScopePolicy.shouldShow(true, true, true, false, false, false, true, false));
    }

    @Test
    public void anActiveSessionAlwaysShows() {
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, true, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, true, false, true, true));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, true, true, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, false, false, true, false, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, false, true, false, false, false));
    }

    @Test
    public void aWaitingTranscriptKeepsTheBubbleReachable() {
        // The text on the clipboard must stay one focus + one tap away:
        // focusing any field shows the pill with its paste badge, with
        // or without accessibility, keyboard up or not.
        assertTrue(OverlayScopePolicy.shouldShow(true, true, true, true, false, true, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, true, true, false, true, false, false));
        assertTrue(OverlayScopePolicy.shouldShow(true, false, false, false, false, true, false, false));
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
