package dev.notune.transcribe;

/**
 * Decides whether the floating bubble belongs on screen when the user has asked
 * for it to follow text fields.
 *
 * <p>Desktop dictation bubbles (Wispr Flow and friends) do not hover over the
 * whole phone: the control appears when a text field in another app takes input
 * focus and gets out of the way as soon as the user moves on. That is the
 * behaviour this policy encodes, and it is intentionally conservative: an
 * active session, a finished transcript waiting for Insert, or an open card
 * always wins over the scope, so the control never disappears while the user
 * is actually using it.
 *
 * <p>Everything here is pure and side-effect free, so the whole decision
 * table is unit-testable off-device (see {@code OverlayScopePolicyTest}).
 */
final class OverlayScopePolicy {

    /**
     * How long a lost text-field focus is tolerated before hiding. Some
     * apps tear the field down and rebuild it when the keyboard opens (the
     * window switches first and the field reports focus a moment later), so
     * hiding on the first event would flicker the pill away exactly when the
     * user starts typing.
     */
    static final long HIDE_DELAY_MS = 400L;

    private OverlayScopePolicy() {
    }

    /**
     * Whether an explicit snooze keeps the pill off screen.
     *
     * <p>Dragging the pill onto the hide target means "not now", not "stop":
     * the control leaves the screen but the service keeps running, so the next
     * text field (or the notification's Show action) brings it straight back
     * without asking for the overlay permission again. An active session always
     * wins, like everywhere else in this policy: a recording, a transcript
     * waiting for Insert or an open card is something the user is using.
     */
    static boolean shouldHideForSnooze(boolean snoozed, boolean sessionActive) {
        return snoozed && !sessionActive;
    }

    /**
     * Whether the overlay should currently be on screen.
     *
     * @param scopeEnabled      the user's "only in text fields" switch
     * @param accessibilityReady the accessibility service is connected, so the
     *                          focus of another app can be observed at all
     * @param stateKnown        at least one focus event has arrived since the
     *                          overlay started; before that the bubble stays
     *                          out of the way, because "a field is focused"
     *                          has not been observed yet
     * @param sessionActive     recording, transcribing, an open card, or a
     *                          transcript waiting for Insert
     * @param textFieldFocused  an editable field in another app holds input
     *                          focus
     */
    static boolean shouldShow(boolean scopeEnabled,
                              boolean accessibilityReady,
                              boolean stateKnown,
                              boolean sessionActive,
                              boolean textFieldFocused) {
        if (!scopeEnabled) return true;
        if (!accessibilityReady) return true;
        if (sessionActive) return true;
        // Only show once a field has actually been seen holding focus: the
        // pill is a control for the field the user is typing into, not a
        // badge over every screen.
        return stateKnown && textFieldFocused;
    }
}
