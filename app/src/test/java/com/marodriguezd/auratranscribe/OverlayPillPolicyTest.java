package com.marodriguezd.auratranscribe;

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
    public void theRestingPillAlwaysShowsTheAuraMark() {
        // The mark is the standby icon and never leaves: a transcript
        // waiting on the clipboard used to replace it with the paste
        // glyph, and now rides next to it as a badge instead (Wispr
        // Flow: standby icon plus a copy icon).
        assertEquals(OverlayPillPolicy.Glyph.MARK, OverlayPillPolicy.restingGlyph());
    }

    @Test
    public void theRestingPasteBadgeShowsOnlyWhileATranscriptWaits() {
        assertTrue(OverlayPillPolicy.showsRestingPasteBadge(true));
        assertFalse(OverlayPillPolicy.showsRestingPasteBadge(false));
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
        // Whatever waits on the idle pill, the glyph itself comes from
        // the resting rule — always the mark — so it always sits on the
        // resting surface: one bubble. Waiting states are badges.
        assertEquals(OverlayPillPolicy.Glyph.MARK, OverlayPillPolicy.restingGlyph());
        assertTrue(OverlayPillPolicy.restingSurface(false, false, false));
    }

    @Test
    public void theRestingBadgeFollowsMissingAccessibilityAlone() {
        assertTrue(OverlayPillPolicy.showsRestingBadge(true));
        assertFalse(OverlayPillPolicy.showsRestingBadge(false));
    }

    @Test
    public void theTwoRestingBadgesCanCoexist() {
        // The no-accessibility clipboard flow raises both at once: the
        // text was copied precisely because the service is off, so the
        // square carries the mark, the paste badge and the error dot,
        // each in its own corner.
        assertTrue(OverlayPillPolicy.showsRestingBadge(true));
        assertTrue(OverlayPillPolicy.showsRestingPasteBadge(true));
    }

    @Test
    public void theRestingAnnouncementPrefersTheWaitingTranscript() {
        // TalkBack acts on what a tap would do: paste first, then the
        // missing accessibility service, then nothing to report.
        assertEquals(OverlayPillPolicy.RestingAnnouncement.PASTE,
                OverlayPillPolicy.restingAnnouncement(true, true));
        assertEquals(OverlayPillPolicy.RestingAnnouncement.PASTE,
                OverlayPillPolicy.restingAnnouncement(true, false));
        assertEquals(OverlayPillPolicy.RestingAnnouncement.NO_ACCESSIBILITY,
                OverlayPillPolicy.restingAnnouncement(false, true));
        assertEquals(OverlayPillPolicy.RestingAnnouncement.PLAIN,
                OverlayPillPolicy.restingAnnouncement(false, false));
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
    public void theCopyNetIsHiddenWhileNoWindowIsOpen() {
        // The M8 safety net exists only inside its post-delivery
        // window: a closed window hides it whatever the copied flag
        // says, so a stale flag can never resurrect the affordance.
        assertEquals(OverlayPillPolicy.CopyAction.HIDDEN,
                OverlayPillPolicy.copyAction(false, false));
        assertEquals(OverlayPillPolicy.CopyAction.HIDDEN,
                OverlayPillPolicy.copyAction(false, true));
    }

    @Test
    public void theCopyNetOffersWhileItsWindowRuns() {
        assertEquals(OverlayPillPolicy.CopyAction.OFFER,
                OverlayPillPolicy.copyAction(true, false));
    }

    @Test
    public void theCopyNetConfirmsOnceTheCopyHasLanded() {
        assertEquals(OverlayPillPolicy.CopyAction.COPIED,
                OverlayPillPolicy.copyAction(true, true));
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
