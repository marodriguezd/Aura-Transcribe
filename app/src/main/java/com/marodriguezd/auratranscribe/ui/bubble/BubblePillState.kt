package com.marodriguezd.auratranscribe.ui.bubble

/**
 * SPIKE (P4) — immutable snapshot of everything the Compose bubble pill
 * paints, and nothing else.
 *
 * The snapshot is a pure value: it is computed OUTSIDE the composition
 * from the same inputs `FloatingOverlayService.updatePillGlyph()` reads
 * today (session state, panel visibility, transcript waiting,
 * accessibility availability) through the same `OverlayPillPolicy`
 * calls — see `BubbleComposeSpike.pillState`, the one adapter function.
 * The composable is then a pure function of this state, which is what
 * makes the §11.1 parity argument mechanical: same policy in, same
 * pixels out.
 *
 * There is deliberately NO text field here. The bubble renders no
 * transcript text (§11.1): the pill shows the Aura mark at rest and the
 * live waveform while a session is active; a partial transcript can
 * never reach this type, so it can never reach the screen.
 */
data class BubblePillState(
    val glyph: BubbleGlyph,
    val restingSurface: Boolean,
    val showsCancel: Boolean,
    val rightCircle: BubbleRightCircle,
    val restingBadge: Boolean,
    val pasteBadge: Boolean,
    val announcement: BubbleAnnouncement?,
) {
    companion object {
        /** The state the service starts in: idle, docked, nothing waiting. */
        val RESTING = BubblePillState(
            glyph = BubbleGlyph.MARK,
            restingSurface = true,
            showsCancel = false,
            rightCircle = BubbleRightCircle.HIDDEN,
            restingBadge = false,
            pasteBadge = false,
            announcement = BubbleAnnouncement.PLAIN,
        )
    }
}

/** Mirror of `OverlayPillPolicy.Glyph` (package-private Java, so the UI
 * package cannot name it; the adapter in `BubbleComposeSpike` maps by
 * name, and `OverlayPillPolicyTest` keeps the source enum honest). */
enum class BubbleGlyph { MIC, BUSY, PASTE, WARNING, MARK }

/** Mirror of `OverlayPillPolicy.RightCircle`. */
enum class BubbleRightCircle { HIDDEN, CONFIRM, SPINNER }

/** Mirror of `OverlayPillPolicy.RestingAnnouncement`. */
enum class BubbleAnnouncement { PASTE, NO_ACCESSIBILITY, PLAIN }
