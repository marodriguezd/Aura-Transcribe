package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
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
    public void aCorroboratingReadingKeepsTheKeyboardVisible() {
        // The height cached from the overlay window's own insets can
        // be a spurious zero (the platform redispatches IME = 0 to a
        // non-focusable overlay while the keyboard is still up) or an
        // open event can be lost entirely: the live WindowManager
        // metrics reading then still reports the keyboard raised, and
        // either reading alone is enough to count it visible.
        assertTrue(OverlayScopePolicy.keyboardVisible(0, 800));
        assertTrue(OverlayScopePolicy.keyboardVisible(800, 0));
        assertTrue(OverlayScopePolicy.keyboardVisible(800, 800));
        assertFalse(OverlayScopePolicy.keyboardVisible(0, 0));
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

    @Test
    public void theFocusLossHomecomingSequencesOrSnapsTheHide() {
        // Trips that did not come from focus loss (service start
        // commands) never touch the hide, hidden or not.
        assertEquals(OverlayScopePolicy.HOMECOMING_PLAIN,
                OverlayScopePolicy.homecoming(false, false));
        assertEquals(OverlayScopePolicy.HOMECOMING_PLAIN,
                OverlayScopePolicy.homecoming(false, true));
        // Focus loss, pill still visible: the hide waits out the trip
        // and is re-armed once the pill is home, so it cannot cancel
        // the move mid-flight and leave the pill GONE at its anchor.
        assertEquals(OverlayScopePolicy.HOMECOMING_SEQUENCED,
                OverlayScopePolicy.homecoming(true, false));
        // Focus loss, hide already landed while the saved spot was
        // being read: the window is placed home invisibly instead of
        // staying GONE at its anchored spot.
        assertEquals(OverlayScopePolicy.HOMECOMING_SNAP,
                OverlayScopePolicy.homecoming(true, true));
    }
}
