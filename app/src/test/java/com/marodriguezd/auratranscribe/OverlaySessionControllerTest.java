package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverlaySessionControllerTest {

    @Test
    public void aFreshControllerIsIdle() {
        OverlaySessionController session = new OverlaySessionController();
        assertEquals(OverlaySessionController.State.IDLE, session.state());
        assertFalse(session.isRecording());
        assertFalse(session.isResultPending());
        assertFalse(session.isActive());
        assertFalse(session.holdsRecording());
        assertEquals(0, session.sessionId());
    }

    @Test
    public void startBeginsRecordingWithAFreshSessionId() {
        OverlaySessionController session = new OverlaySessionController();
        assertTrue(session.start());
        assertEquals(OverlaySessionController.State.RECORDING, session.state());
        assertTrue(session.isRecording());
        assertTrue(session.isActive());
        assertEquals(1, session.sessionId());
    }

    @Test
    public void startIsRefusedWhileTheResultIsPending() {
        OverlaySessionController session = new OverlaySessionController();
        session.start();
        session.stop();
        assertFalse(session.start());
        assertEquals(OverlaySessionController.State.RESULT_PENDING, session.state());
        assertEquals(1, session.sessionId());
    }

    @Test
    public void aRecordingIsNeverStartedTwice() {
        OverlaySessionController session = new OverlaySessionController();
        session.start();
        assertFalse(session.start());
        assertEquals(1, session.sessionId());
    }

    @Test
    public void stopMovesToResultPendingAndDropsTheHold() {
        OverlaySessionController session = new OverlaySessionController();
        session.start();
        session.beginHold();
        session.stop();
        assertEquals(OverlaySessionController.State.RESULT_PENDING, session.state());
        assertFalse(session.isRecording());
        assertTrue(session.isResultPending());
        assertFalse(session.holdsRecording());
        assertFalse(session.finishHold());
    }

    @Test
    public void resetReturnsToIdleWithoutReusingTheSessionId() {
        OverlaySessionController session = new OverlaySessionController();
        session.start();
        session.stop();
        session.reset();
        assertEquals(OverlaySessionController.State.IDLE, session.state());
        assertFalse(session.isActive());
        assertEquals(1, session.sessionId());
        assertTrue(session.start());
        assertEquals(2, session.sessionId());
    }

    @Test
    public void invalidateDropsStaleCallbacksButKeepsTheState() {
        OverlaySessionController session = new OverlaySessionController();
        session.start();
        int started = session.sessionId();
        session.invalidate();
        assertTrue(session.sessionId() > started);
        assertTrue(session.isRecording());
    }

    @Test
    public void aHoldIsFinishedExactlyOnce() {
        OverlaySessionController session = new OverlaySessionController();
        assertFalse(session.finishHold());
        session.start();
        session.beginHold();
        assertTrue(session.holdsRecording());
        assertTrue(session.finishHold());
        assertFalse(session.holdsRecording());
        assertFalse(session.finishHold());
    }

    @Test
    public void stoppingAnIdleControllerDoesNothing() {
        OverlaySessionController session = new OverlaySessionController();
        session.stop();
        assertEquals(OverlaySessionController.State.IDLE, session.state());
        assertEquals(0, session.sessionId());
    }
}
