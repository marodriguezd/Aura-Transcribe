package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayDismissTargetTest {

    private static boolean over(float x, float y, int bubbleX, int bubbleY, int targetY,
                                float density) {
        return OverlayDismissTarget.isOverTarget(x, y, bubbleX, bubbleY, 1080, 1920, targetY,
                density);
    }

    @Test
    public void aDragNearTheBubbleArmsTheTarget() {
        // Bubble center sits 32dp from the top-left corner of the bubble.
        assertTrue(over(500f, 1800f, 500, 1800, 24, 1f));
    }

    @Test
    public void aDragFarFromBothTheBubbleAndTheTargetDoesNotArmIt() {
        assertFalse(over(100f, 100f, 0, 0, 24, 1f));
    }

    @Test
    public void aTouchOnTheHideTargetItselfArmsIt() {
        // Density 1: the target center is screenHeight - targetY - 48
        // (half the 96 dp window since wave 4; the offset fell by the
        // shadow margin, so the centre itself does not move).
        assertTrue(over(540f, 1848f, 0, 0, 24, 1f));
    }

    @Test
    public void theThresholdEdgeIsExclusive() {
        assertFalse(over(540f, 1948f, 0, 0, 24, 1f));
        assertTrue(over(540f, 1947f, 0, 0, 24, 1f));
    }

    @Test
    public void theThresholdScalesWithDensity() {
        // Density 2: threshold 200px, so a 184px miss still arms the target.
        assertTrue(over(540f, 1960f, 0, 0, 48, 2f));
        assertFalse(over(540f, 2160f, 0, 0, 48, 2f));
    }
}
