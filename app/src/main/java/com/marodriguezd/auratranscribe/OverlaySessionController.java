package com.marodriguezd.auratranscribe;

/**
 * Exclusive session state of the floating card: idle, recording, or a result in
 * flight. A start is refused over a pending result, and a session id belongs to
 * exactly one start so callbacks from a cancelled session are dropped.
 */
public final class OverlaySessionController {

    public enum State { IDLE, RECORDING, RESULT_PENDING }

    private State state = State.IDLE;
    private boolean holdRecording;
    // Read from JNI/cpal callback threads while the UI thread starts or
    // invalidates a session, so the id made visible here must never be cached.
    private volatile int sessionId;

    public State state() { return state; }
    public boolean isRecording() { return state == State.RECORDING; }
    public boolean isResultPending() { return state == State.RESULT_PENDING; }
    public boolean isActive() { return state != State.IDLE; }
    public boolean holdsRecording() { return holdRecording; }
    public int sessionId() { return sessionId; }

    /** Starts unless a session is recording or a result is in flight; a refusal keeps state and id. */
    public boolean start() {
        if (state != State.IDLE) return false;
        state = State.RECORDING;
        sessionId++;
        return true;
    }

    public void stop() {
        if (state != State.RECORDING) return;
        state = State.RESULT_PENDING;
        holdRecording = false;
    }

    public void reset() {
        state = State.IDLE;
        holdRecording = false;
    }

    /** Advances the id without changing state, so callbacks of an older session are dropped. */
    public void invalidate() { sessionId++; }

    /** Starts a push-to-talk hold; only the main looper owns the hold flag. */
    public void beginHold() { holdRecording = true; }
    public void endHold() { holdRecording = false; }

    /** Consumes the hold once, so a gesture cannot stop a session it no longer owns. */
    public boolean finishHold() {
        if (!holdRecording) return false;
        holdRecording = false;
        return true;
    }
}
