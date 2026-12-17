package com.marodriguezd.auratranscribe

/**
 * When the floating bubble may be on screen — the Wispr Flow rule: the
 * standby bubble appears only while a writable text field is selected,
 * and steps aside everywhere else. The rule is the
 * `floating_text_field_scope` setting (marker
 * `floating_text_field_scope`, absent = on): with the setting off
 * the bubble is always on screen, as before.
 *
 * Two focus signals feed the rule. With the accessibility service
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
 * Two states always win over the scope: an active session (recording,
 * a result in flight, an open card) is never hidden or interrupted by a
 * focus change, and a transcript waiting on the clipboard keeps the
 * bubble reachable, so focusing the field it belongs in shows the pill
 * with its paste badge and a tap pastes it.
 */
object OverlayScopePolicy {
    const val HIDE_DELAY_MS: Long = 400L

    @JvmStatic
    fun shouldHideForSnooze(snoozed: Boolean, sessionActive: Boolean): Boolean {
        return snoozed && !sessionActive
    }

    /** The trip back to the saved spot runs as-is; nothing about the
     * scope hide changes. */
    const val HOMECOMING_PLAIN: Int = 0

    /** The trip runs first and the scope hide is re-armed when the pill
     * lands, so the hide can never cancel the trip mid-flight. */
    const val HOMECOMING_SEQUENCED: Int = 1

    /** The hide already landed: the window is placed on the saved spot
     * invisibly, so it never reappears at a stale spot. */
    const val HOMECOMING_SNAP: Int = 2

    /**
     * How a trip back to the saved spot treats the scope hide. Focus
     * loss posts the hide ([HIDE_DELAY_MS]) and starts the trip
     * in the same breath, but the trip first reads the saved spot off
     * the main thread — when that read lands after the delay, the hide
     * has already won: its animator cancel kills the trip wherever it
     * stands and the window goes GONE wherever it stood instead of at
     * home (device-observed in the caret-anchoring era: GONE at x=141
     * with the saved spot at x=913). The focus-loss trip therefore
     * sequences the hide (`sequenceHide`): still visible, the
     * pending hide is held and re-armed on arrival; already hidden,
     * the window is snapped home unseen. Trips that did not come from
     * focus loss (service start commands) never touch the hide.
     */
    @JvmStatic
    fun homecoming(sequenceHide: Boolean, hidden: Boolean): Int {
        if (!sequenceHide) return HOMECOMING_PLAIN
        return if (hidden) HOMECOMING_SNAP else HOMECOMING_SEQUENCED
    }

    /**
     * Whether the keyboard counts as visible from the two height
     * readings the overlay has: the height cached from its own window
     * insets and a live WindowManager metrics query. Either reading
     * reporting the keyboard raised is enough. The insets of a
     * non-focusable overlay window are an unreliable sole sensor —
     * the IME belongs to the app underneath, and the platform can
     * redispatch a zero to a window that is not its input target
     * while the keyboard is still up (observed on One UI) — so a
     * spurious zero, or an open event that never arrived, must not
     * hide the bubble over a field the user is typing into.
     */
    @JvmStatic
    fun keyboardVisible(insetsImeHeight: Int, metricsImeHeight: Int): Boolean {
        return insetsImeHeight > 0 || metricsImeHeight > 0
    }

    @JvmStatic
    fun shouldShow(
        scopeEnabled: Boolean,
        accessibilityReady: Boolean,
        keyboardSignalAvailable: Boolean,
        stateKnown: Boolean,
        sessionActive: Boolean,
        transcriptWaiting: Boolean,
        textFieldFocused: Boolean,
        keyboardVisible: Boolean,
    ): Boolean {
        if (!scopeEnabled) return true
        if (sessionActive) return true
        if (transcriptWaiting) return true
        if (accessibilityReady) {
            return stateKnown && (textFieldFocused || keyboardVisible)
        }
        if (!keyboardSignalAvailable) return true
        return keyboardVisible
    }
}
