package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlayPillPolicyTest {

    private static final long NOW = 1_700_000_000_000L;

    private static OverlayPillPolicy.Glyph glyph(boolean recording, boolean pending,
                                                 boolean waiting, boolean noAccessibility) {
        return OverlayPillPolicy.glyph(recording, pending, waiting, noAccessibility);
    }

    @Test
    public void glyphPrefersTheResultInFlight() {
        assertEquals(OverlayPillPolicy.Glyph.BUSY, glyph(false, true, false, false));
        assertEquals(OverlayPillPolicy.Glyph.BUSY, glyph(true, true, false, false));
        assertEquals(OverlayPillPolicy.Glyph.BUSY, glyph(false, true, true, true));
    }

    @Test
    public void glyphKeepsTheMicrophoneWhileRecording() {
        assertEquals(OverlayPillPolicy.Glyph.MIC, glyph(true, false, false, false));
        assertEquals(OverlayPillPolicy.Glyph.MIC, glyph(true, false, false, true));
    }

    @Test
    public void glyphShowsPasteForATranscriptWaitingOnTheClipboard() {
        assertEquals(OverlayPillPolicy.Glyph.PASTE, glyph(false, false, true, false));
        assertEquals(OverlayPillPolicy.Glyph.PASTE, glyph(false, false, true, true));
    }

    @Test
    public void glyphWarnsWhenAccessibilityIsMissing() {
        assertEquals(OverlayPillPolicy.Glyph.WARNING, glyph(false, false, false, true));
    }

    @Test
    public void glyphFallsBackToTheMicrophone() {
        assertEquals(OverlayPillPolicy.Glyph.MIC, glyph(false, false, false, false));
    }

    @Test
    public void theRestingPillShowsTheAuraMark() {
        assertEquals(OverlayPillPolicy.Glyph.MARK, OverlayPillPolicy.restingGlyph(false));
    }

    @Test
    public void theRestingPillKeepsPasteForATranscriptWaiting() {
        assertEquals(OverlayPillPolicy.Glyph.PASTE, OverlayPillPolicy.restingGlyph(true));
    }

    @Test
    public void theRestingSurfaceIsTheOnlyIdleSurface() {
        // Idle is idle however it is reached: freshly started, after a
        // session, after a drag, back from a snooze. The square is the
        // only surface an idle pill may wear.
        assertTrue(OverlayPillPolicy.restingSurface(false, false, false));
    }

    @Test
    public void theCapsuleSurfaceOwnsEveryActiveState() {
        assertFalse(OverlayPillPolicy.restingSurface(true, false, false));
        assertFalse(OverlayPillPolicy.restingSurface(false, true, false));
        assertFalse(OverlayPillPolicy.restingSurface(true, true, false));
        assertFalse(OverlayPillPolicy.restingSurface(false, false, true));
        assertFalse(OverlayPillPolicy.restingSurface(true, true, true));
    }

    @Test
    public void theIdleGlyphNeverLeavesTheRestingRule() {
        // Whatever the idle pill carries — the mark, or paste for a
        // transcript waiting on the clipboard — it comes from the resting
        // rule, so it always sits on the resting surface: one bubble.
        assertEquals(OverlayPillPolicy.Glyph.MARK, OverlayPillPolicy.restingGlyph(false));
        assertEquals(OverlayPillPolicy.Glyph.PASTE, OverlayPillPolicy.restingGlyph(true));
        assertTrue(OverlayPillPolicy.restingSurface(false, false, false));
    }

    @Test
    public void theRestingBadgeShowsOnlyWithTheMarkAndMissingAccessibility() {
        assertTrue(OverlayPillPolicy.showsRestingBadge(true, false));
        assertFalse(OverlayPillPolicy.showsRestingBadge(false, false));
        assertFalse(OverlayPillPolicy.showsRestingBadge(true, true));
        assertFalse(OverlayPillPolicy.showsRestingBadge(false, true));
    }

    @Test
    public void theCapsuleOffersCancelWhileRecordingOrTranscribing() {
        assertTrue(OverlayPillPolicy.showsCancel(true, false));
        assertTrue(OverlayPillPolicy.showsCancel(false, true));
        assertTrue(OverlayPillPolicy.showsCancel(true, true));
        assertFalse(OverlayPillPolicy.showsCancel(false, false));
    }

    @Test
    public void theCapsuleOffersConfirmOnlyWhileRecording() {
        assertTrue(OverlayPillPolicy.showsConfirm(true, false));
        assertFalse(OverlayPillPolicy.showsConfirm(false, true));
        assertFalse(OverlayPillPolicy.showsConfirm(true, true));
        assertFalse(OverlayPillPolicy.showsConfirm(false, false));
    }

    @Test
    public void theRightCircleShowsConfirmWhileRecording() {
        assertEquals(OverlayPillPolicy.RightCircle.CONFIRM,
                OverlayPillPolicy.rightCircle(true, false));
    }

    @Test
    public void theRightCircleShowsTheSpinnerWhileTheResultIsInFlight() {
        assertEquals(OverlayPillPolicy.RightCircle.SPINNER,
                OverlayPillPolicy.rightCircle(false, true));
        assertEquals(OverlayPillPolicy.RightCircle.SPINNER,
                OverlayPillPolicy.rightCircle(true, true));
    }

    @Test
    public void theRightCircleIsHiddenWhenTheCapsuleIsJustTheCentrePill() {
        assertEquals(OverlayPillPolicy.RightCircle.HIDDEN,
                OverlayPillPolicy.rightCircle(false, false));
    }

    @Test
    public void snoozeLastsTenMinutes() {
        assertEquals(600_000L, OverlayPillPolicy.SNOOZE_MS);
        assertEquals(600_000L, OverlayPillPolicy.snoozeRemaining(
                OverlayPillPolicy.snoozeMarker(NOW), NOW));
        assertEquals(300_000L, OverlayPillPolicy.snoozeRemaining(
                OverlayPillPolicy.snoozeMarker(NOW), NOW + 300_000L));
    }

    @Test
    public void anExpiredSnoozeIsOver() {
        String marker = OverlayPillPolicy.snoozeMarker(NOW);
        assertEquals(0L, OverlayPillPolicy.snoozeRemaining(marker, NOW + 600_000L));
        assertEquals(0L, OverlayPillPolicy.snoozeRemaining(marker, NOW + 605_000L));
    }

    @Test
    public void noMarkerMeansNoSnooze() {
        assertEquals(-1L, OverlayPillPolicy.snoozeRemaining(null, NOW));
        assertEquals(-1L, OverlayPillPolicy.snoozeRemaining("", NOW));
    }

    @Test
    public void aLegacyOrUnreadableMarkerKeepsTheFullWindow() {
        assertEquals(600_000L, OverlayPillPolicy.snoozeRemaining("1", NOW));
        assertEquals(600_000L, OverlayPillPolicy.snoozeRemaining("not-a-number", NOW));
    }

    @Test
    public void aFutureDeadlineIsClampedToTheWindow() {
        String day = Long.toString(NOW + 86_400_000L);
        assertEquals(600_000L, OverlayPillPolicy.snoozeRemaining(day, NOW));
    }
}
