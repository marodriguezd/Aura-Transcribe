package com.marodriguezd.auratranscribe.ui.bubble

/**
 * Immutable snapshot of everything the expanded card paints.
 *
 * Everything the View-era service copied view-to-view in `copyChrome`
 * on a theme re-inflation is a field here: the card is a pure function
 * of this state, and a theme change is a state push, not a rebuild.
 * The header stop carries no field of its own — it is visible exactly
 * while [recording] (§11.1), derived at composition time so the rule
 * cannot drift from the session state it mirrors.
 *
 * Like [BubblePillState], there is deliberately NO transcript field:
 * the card shows status, waveform and actions, never the dictated
 * text (§11.1). A pending result exists only as [insertVisible].
 */
data class BubbleCardState(
    /** Status line text, already resolved by the service (it owns the
     * string resources and the state machine that picks them). */
    val statusText: String = "",
    /** A session is recording: drives the status dot, the waveform
     * colour, the record circle and the header stop's visibility. */
    val recording: Boolean = false,
    /** The header progress spinner (a result is being processed). */
    val progressVisible: Boolean = false,
    /** The hint line under the record row ("" hides it). */
    val hintText: String = "",
    /** Post-processing switch state in the action strip. */
    val ppChecked: Boolean = false,
    /** The switch stays disabled until its stored value has been read. */
    val ppEnabled: Boolean = true,
    /** The stored bubble mode is EXPANDED: the mode button offers the
     * compact shape (its label names the mode it switches TO). */
    val expandedMode: Boolean = false,
    /** The card's own cancel button (a session is active). */
    val cancelVisible: Boolean = false,
    /** A transcript is waiting for the manual Insert action. */
    val insertVisible: Boolean = false,
    /** The action strip (switch, mode, cancel, close) is expanded. */
    val stripExpanded: Boolean = false,
    /** The header chevron's rotation (0 or 180), pushed by the service
     * with [chevronAnimated] saying whether the turn animates (200 ms)
     * or jumps — the View era animated the chevron's rotation unless
     * touch exploration was on, and snapped it on every panel open. */
    val chevronRotation: Float = 0f,
    val chevronAnimated: Boolean = false,
    /** The first-use tutorial block is on the card. */
    val tutorialVisible: Boolean = false,
    /** The record row is on the card (hidden only while the delivery
     * confirmation owns the card body). */
    val recordRowVisible: Boolean = true,
    /** The record-row mic wears the headset icon (Bluetooth route). */
    val headsetIcon: Boolean = false,
    /** Card surface opacity from `OverlayTheming.cardSurfaceAlpha`
     * (255 unless the cross-window blur lets it go translucent). */
    val surfaceAlpha: Int = 255,
)
