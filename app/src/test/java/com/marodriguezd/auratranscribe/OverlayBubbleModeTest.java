package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayBubbleModeTest {

    @Test
    public void anAbsentMarkerMeansCompact() {
        // Capsule-first is the default: an install that never touched the
        // mode button has no marker, and the absence itself carries the
        // new default — nothing is written on load to migrate it.
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse(null));
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse(""));
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse("   "));
    }

    @Test
    public void anUnknownMarkerMeansCompact() {
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse("wide"));
        assertEquals(OverlayBubbleMode.Mode.COMPACT, OverlayBubbleMode.parse("COMPACT"));
    }

    @Test
    public void aStoredExpandedValueIsAnExplicitChoice() {
        // The marker is only ever written by the mode button, so a stored
        // "expanded" is always a deliberate choice and still parses as
        // EXPANDED (it drives the mode button's label and its mid-session
        // apply) — but since the tap-to-capsule change it no longer opens
        // the card at session start.
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse("expanded"));
        assertEquals(OverlayBubbleMode.Mode.EXPANDED, OverlayBubbleMode.parse("  expanded\n"));
        assertFalse(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.parse("expanded")));
        assertFalse(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.parse(null)));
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
    public void noModeOpensTheCardAtSessionStart() {
        // A tap on the idle pill starts dictating on the three-piece
        // capsule in both modes; the stored mode must never resurrect
        // the card at session start.
        assertFalse(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.Mode.EXPANDED));
        assertFalse(OverlayBubbleMode.opensCardAtSessionStart(
                OverlayBubbleMode.Mode.COMPACT));
    }

    @Test
    public void processingNeverOpensTheCardInEitherMode() {
        // Processing lives on the capsule (dimmed waveform + spinner in
        // the right circle); the card waits for the final text.
        assertFalse(OverlayBubbleMode.opensCardOnProcessing(
                OverlayBubbleMode.Mode.EXPANDED));
        assertFalse(OverlayBubbleMode.opensCardOnProcessing(
                OverlayBubbleMode.Mode.COMPACT));
    }

    @Test
    public void onlyAFailedDeliveryOpensTheCardOnTheFinalText() {
        // Inserted confirms on the pill; copied returns the pill to
        // standby with its paste badge (Wispr Flow: no card, the text
        // waits on the clipboard and a tap pastes it). Only a delivery
        // that landed nowhere opens the card — an error needs its
        // explanation and its Insert action.
        assertFalse(OverlayBubbleMode.opensCardOnFinalText(
                OverlayDelivery.Kind.INSERTED));
        assertFalse(OverlayBubbleMode.opensCardOnFinalText(
                OverlayDelivery.Kind.COPIED));
        assertTrue(OverlayBubbleMode.opensCardOnFinalText(
                OverlayDelivery.Kind.FAILED));
    }

    @Test
    public void theMarkerNameAndValuesAreStable() {
        assertEquals("floating_bubble_mode", OverlayBubbleMode.MARKER);
        assertEquals("expanded", OverlayBubbleMode.VALUE_EXPANDED);
        assertEquals("compact", OverlayBubbleMode.VALUE_COMPACT);
    }
}
