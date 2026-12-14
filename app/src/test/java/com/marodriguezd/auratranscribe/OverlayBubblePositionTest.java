package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class OverlayBubblePositionTest {

    private static int[] parse(String saved) {
        return OverlayBubblePosition.parse(saved, 1080, 1920, 150, 300, 100);
    }

    @Test
    public void anAbsentOrUnparseableMarkerHasNoPosition() {
        assertNull(parse(null));
        assertNull(parse(""));
        assertNull(parse("12"));
        assertNull(parse(",5"));
        assertNull(parse("abc,5"));
        assertNull(parse("1,abc"));
        assertNull(parse("1,2,3"));
    }

    @Test
    public void aSavedSpotInTheMiddleKeepsBothCoordinates() {
        assertArrayEquals(new int[]{500, 300}, parse("500,300"));
    }

    @Test
    public void whitespaceAroundTheNumbersIsIgnored() {
        assertArrayEquals(new int[]{12, 34}, parse(" 12 , 34 "));
    }

    @Test
    public void aZeroOrNegativeXBecomesTheLeftRestingPill() {
        assertArrayEquals(new int[]{0, 300}, parse("0,300"));
        assertArrayEquals(new int[]{0, 300}, parse("-40,300"));
    }

    @Test
    public void aSpotInsideTheRestingPillWidthBecomesTheRightRestingPill() {
        assertArrayEquals(new int[]{930, 300}, parse("1079,300"));
        assertArrayEquals(new int[]{930, 300}, parse("930,300"));
    }

    @Test
    public void aWideSpotIsPulledBackInsideTheScreen() {
        assertArrayEquals(new int[]{780, 300}, parse("900,300"));
    }

    @Test
    public void yIsClampedToTheScreenWithNoStatusBar() {
        assertArrayEquals(new int[]{500, 1820}, parse("500,5000"));
        assertArrayEquals(new int[]{500, 0}, parse("500,-5"));
    }

    @Test
    public void formatWritesTheMarkerForm() {
        assertEquals("500,300", OverlayBubblePosition.format(500, 300));
        assertEquals("0,0", OverlayBubblePosition.format(0, 0));
    }

    @Test
    public void aFormattedPositionParsesBackToTheSameSpot() {
        assertArrayEquals(new int[]{500, 300},
                parse(OverlayBubblePosition.format(500, 300)));
        assertArrayEquals(new int[]{0, 300},
                parse(OverlayBubblePosition.format(0, 300)));
        assertArrayEquals(new int[]{930, 1820},
                parse(OverlayBubblePosition.format(930, 1820)));
    }

    @Test
    public void restingYKeepsThePaintedYWhenNothingIsDisplaced() {
        assertEquals(1500, OverlayBubblePosition.restingY(1500, -1));
    }

    @Test
    public void restingYIsThePreKeyboardYWhileTheBubbleIsDisplaced() {
        // Painted at 900 to dodge the keyboard; the user left it at 1500.
        assertEquals(1500, OverlayBubblePosition.restingY(900, 1500));
        assertEquals(0, OverlayBubblePosition.restingY(900, 0));
    }

    @Test
    public void aKeyboardDisplacementShiftsAndReturnsWithoutTouchingTheSavedSpot() {
        // The 2026-12-14 positioning spec: the bubble rests at the
        // user's saved spot and never follows the caret; a keyboard
        // that would cover the spot shifts the bubble up temporarily,
        // and the shift never rewrites the saved spot — when the
        // keyboard closes, the bubble is back exactly where the user
        // left it.
        int savedY = 1500;
        int bubbleHeight = 100;
        int screenHeight = 1920;
        int statusBar = 0;
        int imeHeight = 600;
        int margin = 48;

        int displacedY = OverlayWindowGeometry.clampYAboveKeyboard(
                savedY, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
        assertEquals(screenHeight - imeHeight - margin - bubbleHeight, displacedY);
        // While displaced, what a save persists is still the user's Y.
        assertEquals(savedY, OverlayBubblePosition.restingY(displacedY, savedY));
        // Keyboard gone: the clamp leaves the saved Y exactly as it was.
        assertEquals(savedY, OverlayWindowGeometry.clampYAboveKeyboard(
                savedY, bubbleHeight, screenHeight, statusBar, 0, margin));
    }
}
