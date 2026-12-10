package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OverlayWindowGeometryTest {

    @Test
    public void aPillLeftOfCentreSnapsToTheLeftEdge() {
        assertEquals(0, OverlayWindowGeometry.calculateNearestEdgeX(100, 120, 1080));
    }

    @Test
    public void aPillRightOfCentreSnapsToTheRightEdge() {
        assertEquals(960, OverlayWindowGeometry.calculateNearestEdgeX(800, 120, 1080));
    }

    @Test
    public void theExactMidpointSnapsRightAndOnePixelLeftSnapsLeft() {
        assertEquals(900, OverlayWindowGeometry.calculateNearestEdgeX(450, 100, 1000));
        assertEquals(0, OverlayWindowGeometry.calculateNearestEdgeX(449, 100, 1000));
    }

    @Test
    public void negativeAndOvershootingPositionsStayInsideTheScreen() {
        assertEquals(0, OverlayWindowGeometry.calculateNearestEdgeX(-200, 120, 1080));
        assertEquals(960, OverlayWindowGeometry.calculateNearestEdgeX(1500, 120, 1080));
        assertEquals(0, OverlayWindowGeometry.calculateNearestEdgeX(0, 150, 100));
    }

    @Test
    public void clampYKeepsTheBubbleBetweenTheStatusBarAndTheBottom() {
        assertEquals(500, OverlayWindowGeometry.clampY(500, 120, 1920, 48));
        assertEquals(48, OverlayWindowGeometry.clampY(10, 120, 1920, 48));
        assertEquals(1800, OverlayWindowGeometry.clampY(2000, 120, 1920, 48));
    }

    @Test
    public void clampYHandlesAZeroStatusBarAndAStatusBarTallerThanTheMaxY() {
        assertEquals(0, OverlayWindowGeometry.clampY(-50, 100, 800, 0));
        assertEquals(700, OverlayWindowGeometry.clampY(900, 100, 800, 0));
        assertEquals(30, OverlayWindowGeometry.clampY(50, 120, 150, 100));
    }

    @Test
    public void restingXUsesTheCompactPillWidthWithoutLeavingTheScreen() {
        assertEquals(0, OverlayWindowGeometry.calculateRestingX(true, 1080, 168));
        assertEquals(1080 - 168, OverlayWindowGeometry.calculateRestingX(false, 1080, 168));
        assertEquals(0, OverlayWindowGeometry.calculateRestingX(true, 1080, 42));
        assertEquals(1038, OverlayWindowGeometry.calculateRestingX(false, 1080, 42));
    }

    @Test
    public void everyRestingWidthStaysFullyVisibleOnBothEdges() {
        int screenWidth = 1000;
        int[] restingWidths = {168, 126, 240};
        for (int restingWidth : restingWidths) {
            int left = OverlayWindowGeometry.calculateRestingX(true, screenWidth, restingWidth);
            int right = OverlayWindowGeometry.calculateRestingX(false, screenWidth, restingWidth);
            assertEquals(0, left);
            assertTrue(right >= 0);
            assertEquals(restingWidth, screenWidth - right);
        }
    }

    @Test
    public void imeAvoidanceLiftsACoveredBubbleAboveTheKeyboard() {
        int targetY = OverlayWindowGeometry.calculateImeAvoidanceY(
                1500, 120, 1920, 48, 600, 24);
        assertEquals(1176, targetY);
        assertTrue(targetY + 120 <= 1920 - 600);
    }

    @Test
    public void imeAvoidanceLeavesAnUncoveredBubbleAlone() {
        assertEquals(500, OverlayWindowGeometry.calculateImeAvoidanceY(
                500, 120, 1920, 48, 600, 24));
        assertEquals(1500, OverlayWindowGeometry.calculateImeAvoidanceY(
                1500, 120, 1920, 48, 0, 24));
        assertEquals(1500, OverlayWindowGeometry.calculateImeAvoidanceY(
                1500, 120, 1920, 48, -100, 24));
    }

    @Test
    public void imeAvoidanceNeverMovesTheBubbleAboveTheStatusBar() {
        assertEquals(100, OverlayWindowGeometry.calculateImeAvoidanceY(
                500, 200, 1000, 100, 900, 50));
    }

    @Test
    public void theKeyboardClampIsThePlainClampWithoutAKeyboard() {
        assertEquals(500, OverlayWindowGeometry.clampYAboveKeyboard(500, 120, 1920, 48, 0, 24));
        assertEquals(48, OverlayWindowGeometry.clampYAboveKeyboard(10, 120, 1920, 48, 0, 24));
        assertEquals(1800, OverlayWindowGeometry.clampYAboveKeyboard(2000, 120, 1920, 48, 0, 24));
        assertEquals(1800, OverlayWindowGeometry.clampYAboveKeyboard(2000, 120, 1920, 48, -100, 24));
    }

    @Test
    public void theKeyboardClampLiftsACoveredBubbleAboveTheKeyboard() {
        int targetY = OverlayWindowGeometry.clampYAboveKeyboard(
                1500, 120, 1920, 48, 600, 24);
        assertEquals(1176, targetY);
        // The bottom edge lands exactly one margin above the keyboard top.
        assertEquals(1920 - 600 - 24, targetY + 120);
    }

    @Test
    public void theKeyboardClampLeavesAnUncoveredBubbleAlone() {
        assertEquals(500, OverlayWindowGeometry.clampYAboveKeyboard(
                500, 120, 1920, 48, 600, 24));
        // Resting exactly at the ceiling is already legal.
        assertEquals(1176, OverlayWindowGeometry.clampYAboveKeyboard(
                1176, 120, 1920, 48, 600, 24));
    }

    @Test
    public void theKeyboardClampStillRespectsTheStatusBarAndTheScreenBottom() {
        // Above the status bar stays above it, keyboard or not.
        assertEquals(48, OverlayWindowGeometry.clampYAboveKeyboard(10, 120, 1920, 48, 600, 24));
        // A keyboard taller than the screen leaves the bubble at the
        // status-bar floor instead of pushing it off the top.
        assertEquals(100, OverlayWindowGeometry.clampYAboveKeyboard(
                500, 200, 1000, 100, 900, 50));
    }

    @Test
    public void theKeyboardClampKeepsTheBubbleWholeOnAShortScreen() {
        // Bubble taller than the space above the keyboard: the floor
        // wins and the bubble stays fully reachable at the top.
        int targetY = OverlayWindowGeometry.clampYAboveKeyboard(
                700, 300, 800, 40, 600, 24);
        assertEquals(40, targetY);
    }

    @Test
    public void theEffectiveBottomInsetIsTheNavigationBarWithoutAKeyboard() {
        assertEquals(80, OverlayWindowGeometry.effectiveBottomInset(80, 0, 24));
        assertEquals(80, OverlayWindowGeometry.effectiveBottomInset(80, -100, 24));
        assertEquals(0, OverlayWindowGeometry.effectiveBottomInset(0, 0, 24));
    }

    @Test
    public void theEffectiveBottomInsetCountsTheKeyboardAndItsMargin() {
        assertEquals(624, OverlayWindowGeometry.effectiveBottomInset(80, 600, 24));
        assertEquals(600, OverlayWindowGeometry.effectiveBottomInset(0, 600, 0));
        // A navigation inset taller than the keyboard keeps winning.
        assertEquals(900, OverlayWindowGeometry.effectiveBottomInset(900, 600, 24));
    }

    @Test
    public void theThreePieceRowGrowsOneCircleAndOneGapPerVisibleEndPiece() {
        int circle = 144; // 48 dp at 3x density
        int gap = 24; // 8 dp at 3x density
        int centre = 306; // 102 dp at 3x density
        assertEquals(centre,
                OverlayWindowGeometry.threePieceRowWidth(centre, false, false, circle, gap));
        assertEquals(centre + circle + gap,
                OverlayWindowGeometry.threePieceRowWidth(centre, true, false, circle, gap));
        assertEquals(centre + gap + circle,
                OverlayWindowGeometry.threePieceRowWidth(centre, false, true, circle, gap));
        assertEquals(centre + circle + gap + gap + circle,
                OverlayWindowGeometry.threePieceRowWidth(centre, true, true, circle, gap));
    }

    @Test
    public void theWindowKeepsTheShadowMarginOnBothSidesOfTheRow() {
        assertEquals(552, OverlayWindowGeometry.windowWidthForRow(504, 24));
        assertEquals(216, OverlayWindowGeometry.windowWidthForRow(168, 24));
    }

    @Test
    public void theRestingWindowIsThePillPlusItsShadowMargin() {
        // 56 dp resting pill + 8 dp shadow margin per side, at 3x density.
        int restingWindow = OverlayWindowGeometry.windowWidthForRow(168, 24);
        assertEquals(216, restingWindow);
        assertEquals(0, OverlayWindowGeometry.calculateRestingX(true, 1080, restingWindow));
        assertEquals(1080 - restingWindow,
                OverlayWindowGeometry.calculateRestingX(false, 1080, restingWindow));
    }

    @Test
    public void anOrientationChangeKeepsTheRightEdgeAttached() {
        int oldScreenWidth = 1080;
        int newScreenWidth = 2400;
        int scaledX = (int) ((long) 960 * newScreenWidth / oldScreenWidth);
        assertEquals(2280, OverlayWindowGeometry.calculateNearestEdgeX(scaledX, 120, newScreenWidth));
    }
}
