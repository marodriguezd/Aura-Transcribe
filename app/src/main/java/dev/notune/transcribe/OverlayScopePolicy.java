package dev.notune.transcribe;

final class OverlayScopePolicy {
    static final long HIDE_DELAY_MS = 400L;

    private OverlayScopePolicy() {
    }

    static boolean shouldHideForSnooze(boolean snoozed, boolean sessionActive) {
        return snoozed && !sessionActive;
    }

    static boolean shouldShow(boolean scopeEnabled,
                              boolean accessibilityReady,
                              boolean stateKnown,
                              boolean sessionActive,
                              boolean textFieldFocused) {
        if (!scopeEnabled) return true;
        if (!accessibilityReady) return true;
        if (sessionActive) return true;
        return stateKnown && textFieldFocused;
    }
}
