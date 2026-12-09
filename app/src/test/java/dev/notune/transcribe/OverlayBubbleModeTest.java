package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayBubbleModeTest {

    @Test
    public void anAbsentMarkerMeansExpanded() {
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse(null));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse(""));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse("   "));
    }

    @Test
    public void anUnknownMarkerMeansExpanded() {
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse("wide"));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse("EXPANDED"));
    }

    @Test
    public void compactParsesAndRoundTrips() {
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse("compact"));
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse("  compact\n"));
        assertEquals("compact",
                OverlayBubbleMode.serialize(OverlayBubbleMode.Mode.COMPACT));
        assertEquals("expanded",
                OverlayBubbleMode.serialize(OverlayBubbleMode.Mode.EXPANDED));
        assertEquals(OverlayBubbleMode.Mode.COMPACT,
                OverlayBubbleMode.parse(
                        OverlayBubbleMode.serialize(OverlayBubbleMode.Mode.COMPACT)));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED,
                OverlayBubbleMode.parse(
                        OverlayBubbleMode.serialize(OverlayBubbleMode.Mode.EXPANDED)));
    }

    @Test
    public void toggleFlipsBothWays() {
        assertEquals(OverlayBubbleMode.Mode.COMPACT,
                OverlayBubbleMode.toggle(OverlayBubbleMode.Mode.EXPANDED));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED,
                OverlayBubbleMode.toggle(OverlayBubbleMode.Mode.COMPACT));
    }

    @Test
    public void onlyExpandedOpensTheCardAtSessionStart() {
        assertTrue(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.Mode.EXPANDED));
        assertFalse(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.Mode.COMPACT));
    }

    @Test
    public void stoppingOpensTheCardOnTheSpinnerInBothModes() {
        assertTrue(OverlayBubbleMode.opensCardOnProcessing(
                OverlayBubbleMode.Mode.EXPANDED));
        assertTrue(OverlayBubbleMode.opensCardOnProcessing(
                OverlayBubbleMode.Mode.COMPACT));
    }

    @Test
    public void theMarkerNameAndValuesAreStable() {
        assertEquals("floating_bubble_mode", OverlayBubbleMode.MARKER);
        assertEquals("expanded", OverlayBubbleMode.VALUE_EXPANDED);
        assertEquals("compact", OverlayBubbleMode.VALUE_COMPACT);
    }
}
