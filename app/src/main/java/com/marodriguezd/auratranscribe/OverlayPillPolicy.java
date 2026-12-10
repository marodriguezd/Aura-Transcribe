package com.marodriguezd.auratranscribe;

final class OverlayPillPolicy {
    enum Glyph {
        MIC,

        BUSY,

        PASTE,

        WARNING,

        MARK
    }

    static final long SNOOZE_MS = 10L * 60L * 1000L;
    private static final long MIN_DEADLINE_MS = 1_000_000_000_000L;

    private OverlayPillPolicy() {
    }

    static Glyph glyph(boolean recording,
                       boolean resultPending,
                       boolean transcriptWaiting,
                       boolean accessibilityMissing) {
        if (resultPending) return Glyph.BUSY;
        if (recording) return Glyph.MIC;
        if (transcriptWaiting) return Glyph.PASTE;
        if (accessibilityMissing) return Glyph.WARNING;
        return Glyph.MIC;
    }

    /**
     * What the resting (docked, idle) pill draws. Rest is the brand
     * surface, not a state surface: the Aura mark ({@link Glyph#MARK})
     * owns it, the way the Wispr Flow resting bubble carries its own
     * brand glyph — always, now: a transcript waiting on the clipboard no
     * longer evicts the mark with the paste glyph, it becomes a corner
     * badge next to it ({@link #showsRestingPasteBadge}), the way Wispr
     * Flow's bubble returns to its standby icon with a copy affordance
     * when the text could not be pasted and was copied instead. The live
     * waveform belongs to active states only, and a missing accessibility
     * service is the other corner badge ({@link #showsRestingBadge}),
     * while the full warning still shows in the card when the user taps
     * the bubble. The active-state precedence in {@link #glyph} is
     * untouched: paste still owns the pill there.
     */
    static Glyph restingGlyph() {
        return Glyph.MARK;
    }

    /** The resting warning badge: shown exactly when the accessibility
     * service is missing, so the warning is present without evicting the
     * brand glyph. It coexists with the paste badge — the no-accessibility
     * clipboard flow raises both at once (the text was copied precisely
     * because the service is off), each in its own corner. */
    static boolean showsRestingBadge(boolean accessibilityMissing) {
        return accessibilityMissing;
    }

    /** The resting paste badge: a transcript waiting on the clipboard
     * keeps the Aura mark and gains a small copy/paste badge in the
     * opposite corner — the standby icon plus a copy icon, as in Wispr
     * Flow — instead of the paste glyph replacing the mark. Tapping the
     * pill still pastes (or retries) exactly as the paste glyph did. */
    static boolean showsRestingPasteBadge(boolean transcriptWaiting) {
        return transcriptWaiting;
    }

    /** What TalkBack announces for the resting pill. The mark is silent
     * about state, so the announcement carries what the badges show: a
     * transcript waiting to be pasted first (it is the actionable state,
     * and the one a tap acts on), then the missing accessibility service
     * (as the warning glyph used to announce), then the plain bubble
     * description. */
    enum RestingAnnouncement {
        PASTE,

        NO_ACCESSIBILITY,

        PLAIN
    }

    static RestingAnnouncement restingAnnouncement(boolean transcriptWaiting,
                                                   boolean accessibilityMissing) {
        if (transcriptWaiting) return RestingAnnouncement.PASTE;
        if (accessibilityMissing) return RestingAnnouncement.NO_ACCESSIBILITY;
        return RestingAnnouncement.PLAIN;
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
    static boolean restingSurface(boolean recording, boolean resultPending,
                                  boolean panelOpen) {
        return !recording && !resultPending && !panelOpen;
    }

    static boolean showsCancel(boolean recording, boolean resultPending) {
        return recording || resultPending;
    }

    static boolean showsConfirm(boolean recording, boolean resultPending) {
        return recording && !resultPending;
    }

    /** What the right-hand circle of the three-piece capsule shows. */
    enum RightCircle {
        HIDDEN,

        CONFIRM,

        SPINNER
    }

    /** The right circle is the confirm [✓] while recording, and the
     * processing spinner in the same spot while the result is in flight
     * (Wispr photo _8: the spinner takes the confirm's place, so the
     * capsule keeps its symmetry); otherwise the circle is hidden and the
     * capsule is just the centre pill. */
    static RightCircle rightCircle(boolean recording, boolean resultPending) {
        if (resultPending) return RightCircle.SPINNER;
        if (recording) return RightCircle.CONFIRM;
        return RightCircle.HIDDEN;
    }

    static String snoozeMarker(long nowMs) {
        return Long.toString(nowMs + SNOOZE_MS);
    }

    static long snoozeRemaining(String marker, long nowMs) {
        if (marker == null || marker.isEmpty()) return -1L;
        long deadline;
        try {
            deadline = Long.parseLong(marker.trim());
        } catch (NumberFormatException e) {
            return SNOOZE_MS;
        }
        if (deadline < MIN_DEADLINE_MS) return SNOOZE_MS;
        long remaining = deadline - nowMs;
        if (remaining <= 0) return 0L;

        return Math.min(remaining, SNOOZE_MS);
    }
}
