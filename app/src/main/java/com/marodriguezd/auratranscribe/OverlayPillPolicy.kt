package com.marodriguezd.auratranscribe

object OverlayPillPolicy {
    enum class Glyph {
        MIC,

        BUSY,

        PASTE,

        WARNING,

        MARK
    }

    const val SNOOZE_MS: Long = 10L * 60L * 1000L
    private const val MIN_DEADLINE_MS: Long = 1_000_000_000_000L

    @JvmStatic
    fun glyph(
        recording: Boolean,
        resultPending: Boolean,
        transcriptWaiting: Boolean,
        accessibilityMissing: Boolean,
    ): Glyph {
        if (resultPending) return Glyph.BUSY
        if (recording) return Glyph.MIC
        if (transcriptWaiting) return Glyph.PASTE
        if (accessibilityMissing) return Glyph.WARNING
        return Glyph.MIC
    }

    /**
     * What the resting (docked, idle) pill draws. Rest is the brand
     * surface, not a state surface: the Aura mark ([Glyph.MARK])
     * owns it, the way the Wispr Flow resting bubble carries its own
     * brand glyph — always, now: a transcript waiting on the clipboard no
     * longer evicts the mark with the paste glyph, it becomes a corner
     * badge next to it ([showsRestingPasteBadge]), the way Wispr
     * Flow's bubble returns to its standby icon with a copy affordance
     * when the text could not be pasted and was copied instead. The live
     * waveform belongs to active states only, and a missing accessibility
     * service is the other corner badge ([showsRestingBadge]),
     * while the full warning still shows in the card when the user taps
     * the bubble. The active-state precedence in [glyph] is
     * untouched: paste still owns the pill there.
     */
    @JvmStatic
    fun restingGlyph(): Glyph {
        return Glyph.MARK
    }

    /** The resting warning badge: shown exactly when the accessibility
     * service is missing, so the warning is present without evicting the
     * brand glyph. It coexists with the paste badge — the no-accessibility
     * clipboard flow raises both at once (the text was copied precisely
     * because the service is off), each in its own corner. */
    @JvmStatic
    fun showsRestingBadge(accessibilityMissing: Boolean): Boolean {
        return accessibilityMissing
    }

    /** The resting paste badge: a transcript waiting on the clipboard
     * keeps the Aura mark and gains a small copy/paste badge in the
     * opposite corner — the standby icon plus a copy icon, as in Wispr
     * Flow — instead of the paste glyph replacing the mark. Tapping the
     * pill still pastes (or retries) exactly as the paste glyph did. */
    @JvmStatic
    fun showsRestingPasteBadge(transcriptWaiting: Boolean): Boolean {
        return transcriptWaiting
    }

    /** What TalkBack announces for the resting pill. The mark is silent
     * about state, so the announcement carries what the badges show: a
     * transcript waiting to be pasted first (it is the actionable state,
     * and the one a tap acts on), then the missing accessibility service
     * (as the warning glyph used to announce), then the plain bubble
     * description. */
    enum class RestingAnnouncement {
        PASTE,

        NO_ACCESSIBILITY,

        PLAIN
    }

    @JvmStatic
    fun restingAnnouncement(
        transcriptWaiting: Boolean,
        accessibilityMissing: Boolean,
    ): RestingAnnouncement {
        if (transcriptWaiting) return RestingAnnouncement.PASTE
        if (accessibilityMissing) return RestingAnnouncement.NO_ACCESSIBILITY
        return RestingAnnouncement.PLAIN
    }

    /**
     * Which of the pill's two surfaces is on screen. The pill has exactly
     * two looks: the active capsule row while a session runs (recording
     * or a result in flight) or while the card is open, and the resting
     * square at every other time. Idleness — not the docked/resting flag
     * — decides, because the resting flag only arrives seconds after the
     * pill goes idle (inactivity timer) or never on some paths (service
     * start, theme re-inflation, snooze return): while it was missing,
     * the idle pill wore the active row, which is pixel-for-pixel the
     * pre-capsule-first resting bubble, and the bubble flipped between
     * the two looks. With this rule the idle pill is always the square,
     * from the first frame and on every return path.
     */
    @JvmStatic
    fun restingSurface(recording: Boolean, resultPending: Boolean, panelOpen: Boolean): Boolean {
        return !recording && !resultPending && !panelOpen
    }

    @JvmStatic
    fun showsCancel(recording: Boolean, resultPending: Boolean): Boolean {
        return recording || resultPending
    }

    @JvmStatic
    fun showsConfirm(recording: Boolean, resultPending: Boolean): Boolean {
        return recording && !resultPending
    }

    /** What the resting pill's copy safety net shows (M8: Handy's
     * copy-the-last-transcription function in Wispr Flow's gesture —
     * a copy affordance next to the record surface for a few seconds
     * after a delivery, in case the delivery did not land where the
     * user needed it). The window itself is the service's timer; this
     * derives only what the affordance paints while it runs, the same
     * way [showsCancel] / [showsConfirm] derive the capsule actions:
     * nothing while no window is open, the copy glyph while the offer
     * stands, and the copied confirmation once the tap has landed —
     * the check then rides out the rest of the window, and the pill
     * returns to plain rest when the window closes. */
    enum class CopyAction {
        HIDDEN,

        OFFER,

        COPIED
    }

    @JvmStatic
    fun copyAction(copyWindowOpen: Boolean, copied: Boolean): CopyAction {
        if (!copyWindowOpen) return CopyAction.HIDDEN
        return if (copied) CopyAction.COPIED else CopyAction.OFFER
    }

    /** What the right-hand circle of the three-piece capsule shows. */
    enum class RightCircle {
        HIDDEN,

        CONFIRM,

        SPINNER
    }

    /** The right circle is the confirm [✓] while recording, and the
     * processing spinner in the same spot while the result is in flight
     * (Wispr photo _8: the spinner takes the confirm's place, so the
     * capsule keeps its symmetry); otherwise the circle is hidden and the
     * capsule is just the centre pill. */
    @JvmStatic
    fun rightCircle(recording: Boolean, resultPending: Boolean): RightCircle {
        if (resultPending) return RightCircle.SPINNER
        if (recording) return RightCircle.CONFIRM
        return RightCircle.HIDDEN
    }

    @JvmStatic
    fun snoozeMarker(nowMs: Long): String {
        return (nowMs + SNOOZE_MS).toString()
    }

    @JvmStatic
    fun snoozeRemaining(marker: String?, nowMs: Long): Long {
        if (marker.isNullOrEmpty()) return -1L
        val deadline: Long
        try {
            deadline = marker.trim().toLong()
        } catch (e: NumberFormatException) {
            return SNOOZE_MS
        }
        if (deadline < MIN_DEADLINE_MS) return SNOOZE_MS
        val remaining = deadline - nowMs
        if (remaining <= 0) return 0L

        return minOf(remaining, SNOOZE_MS)
    }
}
