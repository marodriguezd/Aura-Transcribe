package com.marodriguezd.auratranscribe.ui.bubble

import com.marodriguezd.auratranscribe.OverlayPillPolicy

/**
 * Immutable snapshot of everything the Compose bubble pill paints, and
 * nothing else.
 *
 * The snapshot is a pure value: it is computed OUTSIDE the composition
 * from the same inputs `FloatingOverlayService.updatePillGlyph()` read
 * in the View era (session state, panel visibility, transcript waiting,
 * accessibility availability) through the same [OverlayPillPolicy]
 * calls — the service's one adapter function. The composable is then a
 * pure function of this state, which is what makes the §11.1 parity
 * argument mechanical: same policy in, same pixels out.
 *
 * There is deliberately NO text field here. The bubble renders no
 * transcript text (§11.1): the pill shows the Aura mark at rest and the
 * live waveform while a session is active; a partial transcript can
 * never reach this type, so it can never reach the screen.
 */
data class BubblePillState(
    val glyph: OverlayPillPolicy.Glyph,
    val restingSurface: Boolean,
    val showsCancel: Boolean,
    val rightCircle: OverlayPillPolicy.RightCircle,
    val restingBadge: Boolean,
    val pasteBadge: Boolean,
    val announcement: OverlayPillPolicy.RestingAnnouncement?,
    /** A delivery just landed in the field: the resting square swaps
     * the Aura mark for the check while the confirmation hold runs
     * (the View era's `showPillDeliveryConfirmation`). Only meaningful
     * on the resting surface. */
    val deliveryConfirm: Boolean = false,
    /** The M8 copy safety net's affordance next to the resting
     * square, derived by the service through
     * [OverlayPillPolicy.copyAction] while its post-delivery window
     * runs. Only meaningful on the resting surface. Like the rest of
     * this snapshot it carries NO text: the delivered transcript the
     * copy would write lives in the service, never in the pill. */
    val copyAction: OverlayPillPolicy.CopyAction = OverlayPillPolicy.CopyAction.HIDDEN,
) {
    companion object {
        /** The state the service starts in: idle, docked, nothing waiting. */
        val RESTING = BubblePillState(
            glyph = OverlayPillPolicy.Glyph.MARK,
            restingSurface = true,
            showsCancel = false,
            rightCircle = OverlayPillPolicy.RightCircle.HIDDEN,
            restingBadge = false,
            pasteBadge = false,
            announcement = OverlayPillPolicy.RestingAnnouncement.PLAIN,
        )
    }
}
