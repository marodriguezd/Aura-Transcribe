package com.marodriguezd.auratranscribe;

/** When a subtitle partial may start its translation request. */
final class SubtitlePartialPolicy {
    static final long DEBOUNCE_MS = 380L;

    enum Action {
        TRANSLATE,

        DEFER,

        WAIT
    }

    private SubtitlePartialPolicy() {
    }

    static Action decide(boolean busy, long sinceLastMs) {
        if (busy) return Action.WAIT;
        return sinceLastMs < DEBOUNCE_MS ? Action.DEFER : Action.TRANSLATE;
    }

    static long deferDelayMs(long sinceLastMs) { return DEBOUNCE_MS - sinceLastMs; }
}
