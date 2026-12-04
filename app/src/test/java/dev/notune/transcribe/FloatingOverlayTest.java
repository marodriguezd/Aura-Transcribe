package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.*;

public class FloatingOverlayTest {

    @Test
    public void testDeliverTextNullHandling() {
        // Nothing can be delivered without text or without a context to write
        // the clipboard: the overlay must learn that, instead of announcing
        // an insertion that never happened.
        assertEquals(FloatingDictationAccessibilityService.Delivery.FAILED,
                FloatingDictationAccessibilityService.deliverText(null, "hello"));
        assertEquals(FloatingDictationAccessibilityService.Delivery.FAILED,
                FloatingDictationAccessibilityService.deliverText(null, null));
        assertEquals(FloatingDictationAccessibilityService.Delivery.FAILED,
                FloatingDictationAccessibilityService.deliverText(null, ""));
    }

    @Test
    public void testClipboardFallbackNullHandling() {
        assertFalse(FloatingDictationAccessibilityService.copyToClipboardFallback(null, "test"));
        assertFalse(FloatingDictationAccessibilityService.copyToClipboardFallback(null, ""));
    }

    @Test
    public void testAccessibilityServiceInstanceLifecycle() {
        assertNull(FloatingDictationAccessibilityService.getInstance());
        assertFalse(FloatingDictationAccessibilityService.isEnabled());
    }

    @Test
    public void testCalculateNearestEdgeXLeft() {
        int screenWidth = 1080;
        int bubbleWidth = 120;
        // Center X = 100 + 60 = 160 < 540 -> snaps to Left edge (0)
        assertEquals(0, FloatingOverlayService.calculateNearestEdgeX(100, bubbleWidth, screenWidth));
    }

    @Test
    public void testCalculateNearestEdgeXRight() {
        int screenWidth = 1080;
        int bubbleWidth = 120;
        // Center X = 800 + 60 = 860 > 540 -> snaps to Right edge (1080 - 120 = 960)
        assertEquals(960, FloatingOverlayService.calculateNearestEdgeX(800, bubbleWidth, screenWidth));
    }

    @Test
    public void testCalculateNearestEdgeXMidpoint() {
        int screenWidth = 1000;
        int bubbleWidth = 100;
        // Center X = 450 + 50 = 500 == 500 -> Right edge (900)
        assertEquals(900, FloatingOverlayService.calculateNearestEdgeX(450, bubbleWidth, screenWidth));
        // Center X = 449 + 50 = 499 < 500 -> Left edge (0)
        assertEquals(0, FloatingOverlayService.calculateNearestEdgeX(449, bubbleWidth, screenWidth));
    }

    @Test
    public void testClampYWithinBounds() {
        int screenHeight = 1920;
        int bubbleHeight = 120;
        int statusBarHeight = 48;
        // Valid Y within range [48, 1800]
        assertEquals(500, FloatingOverlayService.clampY(500, bubbleHeight, screenHeight, statusBarHeight));
        // Y above status bar -> clamped to status bar
        assertEquals(48, FloatingOverlayService.clampY(10, bubbleHeight, screenHeight, statusBarHeight));
        // Y below screen height -> clamped to (1920 - 120) = 1800
        assertEquals(1800, FloatingOverlayService.clampY(2000, bubbleHeight, screenHeight, statusBarHeight));
    }

    @Test
    public void testRestingPillIgnoresTheFullPillWidth() {
        int screenWidth = 1080;
        int restingWidth = 168; // 56 dp at 3x

        // The resting offset comes from the compact pill's own width, so the
        // full pill's width is not a parameter and cannot push it off screen.
        assertEquals(0, FloatingOverlayService.calculateRestingX(true, screenWidth, restingWidth));
        assertEquals(screenWidth - restingWidth,
                FloatingOverlayService.calculateRestingX(false, screenWidth, restingWidth));
    }

    @Test
    public void testCalculateNearestEdgeXNegativeAndOverflow() {
        int screenWidth = 1080;
        int bubbleWidth = 120;
        // Negative position (e.g. pulled off left) -> snaps to 0
        assertEquals(0, FloatingOverlayService.calculateNearestEdgeX(-200, bubbleWidth, screenWidth));
        // Overflow position beyond screen -> snaps to right edge (960)
        assertEquals(960, FloatingOverlayService.calculateNearestEdgeX(1500, bubbleWidth, screenWidth));
    }

    @Test
    public void testCalculateNearestEdgeXNarrowScreen() {
        // Screen narrower than bubble width
        int screenWidth = 100;
        int bubbleWidth = 150;
        assertEquals(0, FloatingOverlayService.calculateNearestEdgeX(0, bubbleWidth, screenWidth));
    }

    @Test
    public void testClampYZeroStatusBarAndSmallScreen() {
        int screenHeight = 800;
        int bubbleHeight = 100;
        int statusBarHeight = 0;
        assertEquals(0, FloatingOverlayService.clampY(-50, bubbleHeight, screenHeight, statusBarHeight));
        assertEquals(700, FloatingOverlayService.clampY(900, bubbleHeight, screenHeight, statusBarHeight));
    }

    @Test
    public void testRestingPillStaysFullyOnScreen() {
        int screenWidth = 1000;
        int[] restingWidths = {168, 126, 240};

        for (int restingWidth : restingWidths) {
            int left = FloatingOverlayService.calculateRestingX(true, screenWidth, restingWidth);
            int right = FloatingOverlayService.calculateRestingX(false, screenWidth, restingWidth);
            // The 14 dp edge handle rested 75% off screen; the compact pill
            // must stay entirely visible on both edges, or the tap that opens
            // it would miss.
            assertEquals(0, left);
            assertTrue(right >= 0);
            assertEquals(restingWidth, screenWidth - right);
        }
    }

    @Test
    public void testClampYStatusBarLargerThanMaxY() {
        int screenHeight = 150;
        int bubbleHeight = 120;
        int statusBarHeight = 100;
        int clampedY = FloatingOverlayService.clampY(50, bubbleHeight, screenHeight, statusBarHeight);
        assertEquals(30, clampedY);
        assertTrue(clampedY + bubbleHeight <= screenHeight);
    }

    @Test
    public void testOrientationChangeScalingPreservesRightEdge() {
        int oldScreenWidth = 1080;
        int newScreenWidth = 2400;
        int bubbleWidth = 120;
        int rightEdgeXPortrait = 960;

        int scaledX = (int) ((long) rightEdgeXPortrait * newScreenWidth / oldScreenWidth);
        int snappedX = FloatingOverlayService.calculateNearestEdgeX(scaledX, bubbleWidth, newScreenWidth);
        assertEquals(2280, snappedX);
    }

    @Test
    public void testRestingPillKeepsAFullTouchTarget() {
        // 56 dp of pill is 168 px at 3x, which keeps the resting target far
        // above the 14 dp sliver the old edge handle left on screen.
        int restingWidthPx = FloatingOverlayService.RESTING_PILL_WIDTH_DP * 3;

        assertEquals(168, restingWidthPx);
        assertTrue(restingWidthPx > 14 * 3);
    }

    @Test
    public void testCalculateRestingXFlushWithEdge() {
        int screenWidth = 1080;
        int restingWidth = 42;

        // Left edge: exactly 0, flush with the bezel
        assertEquals(0, FloatingOverlayService.calculateRestingX(true, screenWidth, restingWidth));

        // Right edge: screenWidth - restingWidth (1080 - 42 = 1038), flush with
        // the bezel, so the resting pill never leaves a gap at the edge
        int rightResting = FloatingOverlayService.calculateRestingX(false, screenWidth, restingWidth);
        assertEquals(1038, rightResting);
        assertEquals(restingWidth, screenWidth - rightResting);
    }

    @Test
    public void testCalculateImeAvoidanceYWhenCovered() {
        int screenHeight = 1920;
        int bubbleHeight = 120;
        int statusBar = 48;
        int margin = 24;
        int imeHeight = 600; // imeTop = 1920 - 600 = 1320
        int currentY = 1500; // bubble bottom = 1500 + 120 = 1620 > 1320 -> covered

        int targetY = FloatingOverlayService.calculateImeAvoidanceY(currentY, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
        // expected: imeTop - bubbleHeight - margin = 1320 - 120 - 24 = 1176
        assertEquals(1176, targetY);
        assertTrue(targetY + bubbleHeight <= screenHeight - imeHeight);
    }

    @Test
    public void testCalculateImeAvoidanceYWhenNotCovered() {
        int screenHeight = 1920;
        int bubbleHeight = 120;
        int statusBar = 48;
        int margin = 24;
        int imeHeight = 600; // imeTop = 1320
        int currentY = 500; // bubble bottom = 620 < 1320 -> not covered

        int targetY = FloatingOverlayService.calculateImeAvoidanceY(currentY, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
        assertEquals(500, targetY);
    }

    @Test
    public void testCalculateImeAvoidanceYZeroImeHeight() {
        int screenHeight = 1920;
        int bubbleHeight = 120;
        int statusBar = 48;
        int margin = 24;
        assertEquals(1500, FloatingOverlayService.calculateImeAvoidanceY(1500, bubbleHeight, screenHeight, statusBar, 0, margin));
        assertEquals(1500, FloatingOverlayService.calculateImeAvoidanceY(1500, bubbleHeight, screenHeight, statusBar, -100, margin));
    }

    @Test
    public void testCalculateImeAvoidanceYClampedToStatusBar() {
        int screenHeight = 1000;
        int bubbleHeight = 200;
        int statusBar = 100;
        int margin = 50;
        int imeHeight = 900; // imeTop = 100
        // targetY would be 100 - 200 - 50 = -150 -> clamped to statusBar (100)
        int targetY = FloatingOverlayService.calculateImeAvoidanceY(500, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
        assertEquals(statusBar, targetY);
    }
}
