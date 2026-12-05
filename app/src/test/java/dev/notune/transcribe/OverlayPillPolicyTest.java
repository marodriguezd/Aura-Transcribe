package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Plain-JVM coverage for {@link OverlayPillPolicy}: the pill glyph table and
 * the snooze clock. Both are contracts the floating service relies on and
 * neither needs an Android device to check.
 */
public class OverlayPillPolicyTest {

    private static final boolean RECORDING = true;
    private static final boolean IDLE = false;
    private static final boolean PENDING = true;
    private static final boolean NOT_PENDING = false;
    private static final boolean WAITING = true;
    private static final boolean NOT_WAITING = false;
    private static final boolean NO_A11Y = true;
    private static final boolean A11Y = false;

    @Test
    public void testAnIdlePillShowsTheMicrophone() {
        assertEquals(OverlayPillPolicy.Glyph.MIC,
                OverlayPillPolicy.glyph(IDLE, NOT_PENDING, NOT_WAITING, A11Y));
    }

    @Test
    public void testARunningSessionKeepsTheMicrophone() {
        assertEquals(OverlayPillPolicy.Glyph.MIC,
                OverlayPillPolicy.glyph(RECORDING, NOT_PENDING, NOT_WAITING, A11Y));
        // A warning never replaces the glyph under a finger that is recording.
        assertEquals(OverlayPillPolicy.Glyph.MIC,
                OverlayPillPolicy.glyph(RECORDING, NOT_PENDING, NOT_WAITING, NO_A11Y));
    }

    @Test
    public void testAResultInFlightShowsTheSpinner() {
        // The state the user is waiting for wins over everything: a tap while
        // it lasts must not look like an idle pill that starts a session.
        assertEquals(OverlayPillPolicy.Glyph.BUSY,
                OverlayPillPolicy.glyph(IDLE, PENDING, NOT_WAITING, A11Y));
        assertEquals(OverlayPillPolicy.Glyph.BUSY,
                OverlayPillPolicy.glyph(RECORDING, PENDING, NOT_WAITING, A11Y));
        assertEquals(OverlayPillPolicy.Glyph.BUSY,
                OverlayPillPolicy.glyph(IDLE, PENDING, WAITING, NO_A11Y));
    }

    @Test
    public void testAWaitingTranscriptShowsThePasteGlyph() {
        // The text reached the clipboard: one tap on the pill pastes it, so the
        // pill has to look like that action instead of like the microphone.
        assertEquals(OverlayPillPolicy.Glyph.PASTE,
                OverlayPillPolicy.glyph(IDLE, NOT_PENDING, WAITING, A11Y));
        assertEquals(OverlayPillPolicy.Glyph.PASTE,
                OverlayPillPolicy.glyph(IDLE, NOT_PENDING, WAITING, NO_A11Y));
    }

    @Test
    public void testMissingAccessibilityShowsTheWarning() {
        // Without the service the transcript can only go to the clipboard, so
        // the pill says so before the user dictates into it.
        assertEquals(OverlayPillPolicy.Glyph.WARNING,
                OverlayPillPolicy.glyph(IDLE, NOT_PENDING, NOT_WAITING, NO_A11Y));
    }

    @Test
    public void testSnoozeLastsAFixedTenMinutes() {
        assertEquals(10L * 60L * 1000L, OverlayPillPolicy.SNOOZE_MS);
        long now = 1_700_000_000_000L;
        String marker = OverlayPillPolicy.snoozeMarker(now);
        assertEquals(OverlayPillPolicy.SNOOZE_MS,
                OverlayPillPolicy.snoozeRemaining(marker, now));
        // Half the window later, half of it is left.
        assertEquals(OverlayPillPolicy.SNOOZE_MS / 2,
                OverlayPillPolicy.snoozeRemaining(marker, now + OverlayPillPolicy.SNOOZE_MS / 2));
    }

    @Test
    public void testAnExpiredSnoozeIsOver() {
        long now = 1_700_000_000_000L;
        String marker = OverlayPillPolicy.snoozeMarker(now);
        assertEquals(0L, OverlayPillPolicy.snoozeRemaining(marker, now + OverlayPillPolicy.SNOOZE_MS));
        assertEquals(0L,
                OverlayPillPolicy.snoozeRemaining(marker, now + OverlayPillPolicy.SNOOZE_MS + 5_000L));
    }

    @Test
    public void testNoMarkerMeansNoSnooze() {
        assertEquals(-1L, OverlayPillPolicy.snoozeRemaining(null, 1_700_000_000_000L));
        assertEquals(-1L, OverlayPillPolicy.snoozeRemaining("", 1_700_000_000_000L));
    }

    @Test
    public void testALegacyMarkerKeepsTheFullWindow() {
        // Builds before the deadline wrote a bare "1": the pill was snoozed and
        // there is no deadline to read, so the full window starts now instead
        // of dropping the state.
        long now = 1_700_000_000_000L;
        assertEquals(OverlayPillPolicy.SNOOZE_MS,
                OverlayPillPolicy.snoozeRemaining("1", now));
        assertEquals(OverlayPillPolicy.SNOOZE_MS,
                OverlayPillPolicy.snoozeRemaining("not-a-number", now));
    }

    @Test
    public void testTheRemainingWindowNeverGrows() {
        // A deadline far in the future is still clamped to the window: a marker
        // edited on disk must not keep the pill away for longer than ten
        // minutes at a time.
        long now = 1_700_000_000_000L;
        assertEquals(OverlayPillPolicy.SNOOZE_MS, OverlayPillPolicy.snoozeRemaining(
                Long.toString(now + 24L * 60L * 60L * 1000L), now));
    }
}
