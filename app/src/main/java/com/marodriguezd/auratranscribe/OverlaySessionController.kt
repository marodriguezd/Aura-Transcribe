package com.marodriguezd.auratranscribe

/**
 * Exclusive session state of the floating card: idle, recording, or a result in
 * flight. A start is refused over a pending result, and a session id belongs to
 * exactly one start so callbacks from a cancelled session are dropped.
 */
class OverlaySessionController {

    enum class State { IDLE, RECORDING, RESULT_PENDING }

    private var state: State = State.IDLE
    private var holdRecording: Boolean = false

    // Read from JNI/cpal callback threads while the UI thread starts or
    // invalidates a session, so the id made visible here must never be cached.
    @Volatile
    private var sessionId: Int = 0

    fun state(): State = state
    fun isRecording(): Boolean = state == State.RECORDING
    fun isResultPending(): Boolean = state == State.RESULT_PENDING
    fun isActive(): Boolean = state != State.IDLE
    fun holdsRecording(): Boolean = holdRecording
    fun sessionId(): Int = sessionId

    /** Starts unless a session is recording or a result is in flight; a refusal keeps state and id. */
    fun start(): Boolean {
        if (state != State.IDLE) return false
        state = State.RECORDING
        sessionId++
        return true
    }

    fun stop() {
        if (state != State.RECORDING) return
        state = State.RESULT_PENDING
        holdRecording = false
    }

    fun reset() {
        state = State.IDLE
        holdRecording = false
    }

    /** Advances the id without changing state, so callbacks of an older session are dropped. */
    fun invalidate() {
        sessionId++
    }

    /** Starts a push-to-talk hold; only the main looper owns the hold flag. */
    fun beginHold() {
        holdRecording = true
    }

    fun endHold() {
        holdRecording = false
    }

    /** Consumes the hold once, so a gesture cannot stop a session it no longer owns. */
    fun finishHold(): Boolean {
        if (!holdRecording) return false
        holdRecording = false
        return true
    }
}
