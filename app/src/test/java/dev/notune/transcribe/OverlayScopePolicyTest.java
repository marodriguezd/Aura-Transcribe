package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link OverlayScopePolicy}. The point of the policy
 * is that every combination that must not hide the control is spelled out, so
 * these tests are the contract the floating service relies on.
 */
public class OverlayScopePolicyTest {

    private static final boolean SCOPE = true;
    private static final boolean NO_SCOPE = false;
    private static final boolean A11Y = true;
    private static final boolean NO_A11Y = false;
    private static final boolean KNOWN = true;
    private static final boolean UNKNOWN = false;
    private static final boolean SESSION = true;
    private static final boolean IDLE = false;
    private static final boolean FOCUSED = true;
    private static final boolean UNFOCUSED = false;
    private static final boolean SNOOZED = true;
    private static final boolean NOT_SNOOZED = false;

    @Test
    public void testShowsInAFocusedTextField() {
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, KNOWN, IDLE, FOCUSED));
    }

    @Test
    public void testHidesWhenTheFieldLosesFocus() {
        assertFalse(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, KNOWN, IDLE, UNFOCUSED));
    }

    @Test
    public void testScopeOffAlwaysShows() {
        // The previous behaviour (a pill over every app) has to stay one
        // switch away, including before the first focus event.
        assertTrue(OverlayScopePolicy.shouldShow(
                NO_SCOPE, A11Y, UNKNOWN, IDLE, UNFOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                NO_SCOPE, A11Y, KNOWN, IDLE, UNFOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                NO_SCOPE, NO_A11Y, KNOWN, IDLE, UNFOCUSED));
    }

    @Test
    public void testShowsWhenAccessibilityIsUnavailable() {
        // Without the accessibility service the app cannot know whether a
        // field is focused, so it must never hide the bubble and leave the
        // user with nothing to tap.
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, NO_A11Y, KNOWN, IDLE, UNFOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, NO_A11Y, KNOWN, IDLE, FOCUSED));
    }

    @Test
    public void testStaysHiddenUntilAFieldIsSeen() {
        // The pill is a control for the field the user is typing into: until
        // one is seen holding focus, it stays out of the way, even when the
        // user has just turned the scope on.
        assertFalse(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, UNKNOWN, IDLE, UNFOCUSED));
        // A field that is focused but was never reported is not trusted
        // either: the state has to be observed, not assumed.
        assertFalse(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, UNKNOWN, IDLE, FOCUSED));
    }

    @Test
    public void testSnoozeHidesUntilAskedBack() {
        // The hide target means "not now": the pill stays off screen even
        // though a text field is focused, and only an explicit request or the
        // next field brings it back (see the service's leaveSnooze()).
        assertTrue(OverlayScopePolicy.shouldHideForSnooze(SNOOZED, IDLE));
    }

    @Test
    public void testSnoozeNeverHidesAnActiveSession() {
        // Recording, transcribing, an open card or a transcript waiting for
        // Insert are never dropped by a stale snooze: the session wins, as it
        // does everywhere else in this policy.
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(SNOOZED, SESSION));
    }

    @Test
    public void testWithoutASnoozeNothingIsHidden() {
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(NOT_SNOOZED, IDLE));
        assertFalse(OverlayScopePolicy.shouldHideForSnooze(NOT_SNOOZED, SESSION));
    }

    @Test
    public void testAnActiveSessionAlwaysShows() {
        // Recording, transcribing, an open card and a transcript waiting for
        // Insert all keep the control on screen, focused field or not.
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, KNOWN, SESSION, UNFOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, KNOWN, SESSION, FOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, NO_A11Y, KNOWN, SESSION, UNFOCUSED));
        assertTrue(OverlayScopePolicy.shouldShow(
                SCOPE, A11Y, UNKNOWN, SESSION, UNFOCUSED));
    }

    @Test
    public void testHideDelayToleratesARecreatedField() {
        // Long enough for an app that tears its field down and rebuilds it
        // when the keyboard opens, short enough to feel immediate.
        assertTrue(OverlayScopePolicy.HIDE_DELAY_MS >= 250L);
        assertTrue(OverlayScopePolicy.HIDE_DELAY_MS <= 1000L);
    }
}
