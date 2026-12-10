package com.marodriguezd.auratranscribe;

/**
 * When the floating bubble may be on screen — the Wispr Flow rule: the
 * standby bubble appears only while a writable text field is selected,
 * and steps aside everywhere else. The rule is the
 * {@code floating_text_field_scope} setting (marker
 * {@code floating_text_field_scope}, absent = on): with the setting off
 * the bubble is always on screen, as before.
 *
 * <p>Two focus signals feed the rule. With the accessibility service
 * enabled, its focus events are the truth (password, digital and stub
 * fields are already refused by the heuristic, so a "field" here is
 * always a writable one), and a visible keyboard counts too — a field
 * that reports its focus late is still a field. Without accessibility
 * there are no focus events at all: the visible keyboard is the only
 * proxy for "a field where you can write", observed by the overlay
 * itself through its window insets (API 30+). Where even that signal
 * does not exist (API 26–29 without accessibility) the scope cannot
 * know, and the bubble stays on screen rather than making dictation
 * unreachable — the pre-Wispr-scope fallback, kept for those devices.
 *
 * <p>Two states always win over the scope: an active session (recording,
 * a result in flight, an open card) is never hidden or interrupted by a
 * focus change, and a transcript waiting on the clipboard keeps the
 * bubble reachable, so focusing the field it belongs in shows the pill
 * with its paste badge and a tap pastes it.
 */
final class OverlayScopePolicy {
    static final long HIDE_DELAY_MS = 400L;

    private OverlayScopePolicy() {
    }

    static boolean shouldHideForSnooze(boolean snoozed, boolean sessionActive) {
        return snoozed && !sessionActive;
    }

    static boolean shouldShow(boolean scopeEnabled,
                              boolean accessibilityReady,
                              boolean keyboardSignalAvailable,
                              boolean stateKnown,
                              boolean sessionActive,
                              boolean transcriptWaiting,
                              boolean textFieldFocused,
                              boolean keyboardVisible) {
        if (!scopeEnabled) return true;
        if (sessionActive) return true;
        if (transcriptWaiting) return true;
        if (accessibilityReady) {
            return stateKnown && (textFieldFocused || keyboardVisible);
        }
        if (!keyboardSignalAvailable) return true;
        return keyboardVisible;
    }
}
