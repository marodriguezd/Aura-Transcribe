package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OverlayAnchorPolicyTest {

    private static final int SCREEN_W = 1080;
    private static final int SCREEN_H = 2400;
    private static final int TOP_INSET = 80;
    private static final int BOTTOM_INSET = 60;
    private static final int PILL_W = 400;
    private static final int PILL_H = 140;
    private static final int GAP = 30;

    private static int[] anchored(float caretX, float caretTop, float caretBottom, boolean exact) {
        return OverlayAnchorPolicy.offsets(caretX, caretTop, caretBottom, exact,
                PILL_W, PILL_H, SCREEN_W, SCREEN_H, TOP_INSET, BOTTOM_INSET, GAP);
    }

    @Test
    public void sitsAboveTheCaretLineCentredOnIt() {
        int[] at = anchored(500f, 800f, 840f, true);
        assertEquals(500 - PILL_W / 2, at[0]);
        assertEquals(800 - PILL_H - GAP, at[1]);
    }

    @Test
    public void goesUnderTheCaretLineWhenThereIsNoRoomAbove() {
        int[] at = anchored(500f, 120f, 160f, true);
        assertEquals(160 + GAP, at[1]);
        assertTrue(at[1] >= TOP_INSET);
    }

    @Test
    public void clampsInsideBothHorizontalEdges() {
        assertEquals(SCREEN_W - PILL_W - GAP, anchored(1060f, 800f, 840f, true)[0]);
        assertEquals(GAP, anchored(20f, 800f, 840f, true)[0]);
    }

    @Test
    public void neverEndsUnderTheNavigationBar() {
        int[] at = anchored(500f, 2380f, 2395f, true);
        assertTrue(at[1] <= SCREEN_H - BOTTOM_INSET - PILL_H);
    }

    @Test
    public void theFieldOnlyFallbackLinesUpWithTheFieldEdge() {
        int[] at = anchored(100f, 800f, 840f, false);
        assertEquals(100, at[0]);
        assertEquals(800 - PILL_H - GAP, at[1]);
    }

    @Test
    public void anOversizedPillStillStartsOnScreen() {
        int[] at = OverlayAnchorPolicy.offsets(300f, 400f, 440f, true,
                PILL_W, 900, SCREEN_W, 600, TOP_INSET, BOTTOM_INSET, GAP);
        assertTrue(at[0] >= 0);
        assertTrue(at[1] >= 0);
        assertTrue(at[1] <= 600);
    }

    @Test
    public void aPillWiderThanTheScreenClampsToTheLeftGap() {
        int[] at = OverlayAnchorPolicy.offsets(40f, 800f, 840f, true,
                1200, PILL_H, 320, SCREEN_H, TOP_INSET, BOTTOM_INSET, GAP);
        assertEquals(GAP, at[0]);
    }
}
