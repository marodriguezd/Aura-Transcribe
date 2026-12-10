package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayGesturesTest {

    @Test
    public void dragStartsOnlyAfterTheSlop() {
        assertFalse(OverlayGestures.startsDrag(0, 0));
        assertFalse(OverlayGestures.startsDrag(10, 10));
        assertFalse(OverlayGestures.startsDrag(-10, 0));
        assertTrue(OverlayGestures.startsDrag(11, 0));
        assertTrue(OverlayGestures.startsDrag(0, -11));
    }

    @Test
    public void dismissalWinsOverEveryOtherEnding() {
        assertEquals(OverlayGestures.Release.HIDE_FOR_NOW,
                OverlayGestures.onRelease(true, true, true, true, false));
        assertEquals(OverlayGestures.Release.HIDE_FOR_NOW,
                OverlayGestures.onRelease(true, false, false, false, true));
    }

    @Test
    public void aPushToTalkHoldSnapsWithoutTapping() {
        assertEquals(OverlayGestures.Release.SNAP,
                OverlayGestures.onRelease(false, true, true, true, false));
        assertEquals(OverlayGestures.Release.SNAP,
                OverlayGestures.onRelease(false, true, false, false, false));
    }

    @Test
    public void restingTapOpensOnlyWhenNoSessionRan() {
        assertEquals(OverlayGestures.Release.RESTING_TAP,
                OverlayGestures.onRelease(false, false, true, true, false));
        assertEquals(OverlayGestures.Release.SNAP,
                OverlayGestures.onRelease(false, false, true, true, true));
    }

    @Test
    public void tapOnAnOpenCardGoesToThePillTap() {
        assertEquals(OverlayGestures.Release.PILL_TAP,
                OverlayGestures.onRelease(false, false, true, false, false));
    }

    @Test
    public void aDragThatIsNotAClickSnaps() {
        assertEquals(OverlayGestures.Release.SNAP,
                OverlayGestures.onRelease(false, false, false, true, false));
        assertEquals(OverlayGestures.Release.SNAP,
                OverlayGestures.onRelease(false, false, false, false, false));
    }

    @Test
    public void dragOriginXUsesTheRestingSide() {
        assertEquals(0, OverlayGestures.dragOriginX(true, 900, 120));
        assertEquals(780, OverlayGestures.dragOriginX(false, 900, 120));
        assertEquals(0, OverlayGestures.dragOriginX(false, 60, 120));
    }
}
