package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link OverlayAnchorPolicy}. The placement is the
 * only part of the caret anchor that can be checked off-device, so these tests
 * pin every rule the floating service relies on: above the caret's line when
 * there is room, under it near the top of the screen, never over the system
 * bars, and always inside the screen.
 */
public class OverlayAnchorPolicyTest {

    private static final int SCREEN_W = 1080;
    private static final int SCREEN_H = 2400;
    private static final int TOP_INSET = 80;
    private static final int BOTTOM_INSET = 60;
    private static final int PILL_W = 400;
    private static final int PILL_H = 140;
    private static final int GAP = 30;

    private static int[] anchored(float caretX, float caretTop, float caretBottom,
                                  boolean exact) {
        return OverlayAnchorPolicy.offsets(
                caretX, caretTop, caretBottom, exact,
                PILL_W, PILL_H, SCREEN_W, SCREEN_H,
                TOP_INSET, BOTTOM_INSET, GAP);
    }

    @Test
    public void testSitsAboveTheCaretLineAndCentredOnIt() {
        int[] offsets = anchored(500f, 800f, 840f, true);
        // Centred on the caret, one gap above the line it is typing on.
        assertEquals(500 - PILL_W / 2, offsets[0]);
        assertEquals(800 - PILL_H - GAP, offsets[1]);
    }

    @Test
    public void testGoesUnderTheCaretLineNearTheTop() {
        // A field right below the status bar has no room above its line, and
        // covering the text above it would be worse than sitting under it.
        int[] offsets = anchored(500f, 120f, 160f, true);
        assertEquals(160 + GAP, offsets[1]);
        assertTrue(offsets[1] >= TOP_INSET);
    }

    @Test
    public void testStaysInsideTheRightEdge() {
        int[] offsets = anchored(1060f, 800f, 840f, true);
        assertEquals(SCREEN_W - PILL_W - GAP, offsets[0]);
    }

    @Test
    public void testStaysInsideTheLeftEdge() {
        int[] offsets = anchored(20f, 800f, 840f, true);
        assertEquals(GAP, offsets[0]);
    }

    @Test
    public void testNeverEndsUnderTheSystemBars() {
        // A caret line hugging the bottom of the screen: the pill may not be
        // pushed past the navigation bar.
        int[] offsets = anchored(500f, 2380f, 2395f, true);
        assertTrue(offsets[1] <= SCREEN_H - BOTTOM_INSET - PILL_H);
    }

    @Test
    public void testFieldOnlyFallbackLinesUpWithTheField() {
        // Without the caret's own rectangle the column is unknown, so the pill
        // starts at the field's left edge instead of guessing one.
        int[] offsets = anchored(100f, 800f, 840f, false);
        assertEquals(100, offsets[0]);
        assertEquals(800 - PILL_H - GAP, offsets[1]);
    }

    @Test
    public void testTinyScreenStillKeepsThePillOnScreen() {
        // A pill taller than the usable height must still start inside the
        // safe area instead of going negative.
        int[] offsets = OverlayAnchorPolicy.offsets(
                300f, 400f, 440f, true,
                PILL_W, 900, SCREEN_W, 600, TOP_INSET, BOTTOM_INSET, GAP);
        assertTrue(offsets[0] >= 0);
        assertTrue(offsets[1] >= 0);
        assertTrue(offsets[1] <= 600);
    }

    @Test
    public void testNarrowScreenClampsInsteadOfGoingNegative() {
        // A pill wider than the screen: the preferred x would be negative, and
        // a negative offset would put it half off-screen.
        int[] offsets = OverlayAnchorPolicy.offsets(
                40f, 800f, 840f, true,
                1200, PILL_H, 320, SCREEN_H, TOP_INSET, BOTTOM_INSET, GAP);
        assertEquals(GAP, offsets[0]);
    }
}
