package com.marodriguezd.auratranscribe

import java.util.ArrayList
import java.util.Locale

/**
 * Pure SubRip (.srt) rendering: cue numbering from 1, `HH:MM:SS,mmm`
 * timestamps and one text block per cue. No line wrapping is attempted — a
 * cue's text is emitted trimmed, as a single block, and the player wraps it.
 *
 * Cues with null or blank text are skipped (numbering stays contiguous),
 * negative times clamp to zero, and an end that does not come after its start
 * is raised to `start + 1` ms so every emitted cue is valid.
 */
object SrtFormatter {

    /** One subtitle cue: absolute start/end in milliseconds plus its text. */
    class Cue(
        @JvmField val startMs: Long,
        @JvmField val endMs: Long,
        @JvmField val text: String?
    )

    /** Formats one timestamp as `HH:MM:SS,mmm` (hours grow past 99). */
    @JvmStatic
    fun formatTimestamp(ms: Long): String {
        val clamped = Math.max(0L, ms)
        val hours = clamped / 3_600_000L
        val minutes = clamped % 3_600_000L / 60_000L
        val seconds = clamped % 60_000L / 1_000L
        val millis = clamped % 1_000L
        return String.format(
            Locale.ROOT, "%02d:%02d:%02d,%03d",
            hours, minutes, seconds, millis
        )
    }

    /** Renders the cues as a complete .srt document ("" when nothing usable). */
    @JvmStatic
    fun format(cues: List<Cue>?): String {
        if (cues == null || cues.isEmpty()) return ""
        val out = StringBuilder()
        var number = 0
        for (cue in usable(cues)) {
            number++
            val start = Math.max(0L, cue.startMs)
            val end = Math.max(start + 1L, cue.endMs)
            out.append(number).append('\n')
            out.append(formatTimestamp(start)).append(" --> ")
                .append(formatTimestamp(end)).append('\n')
            out.append(cue.text!!.trim()).append('\n')
            out.append('\n')
        }
        return out.toString()
    }

    /** The cues that would be emitted, in order, with blank texts removed. */
    @JvmName("usable")
    @JvmStatic
    internal fun usable(cues: List<Cue?>?): List<Cue> {
        val out = ArrayList<Cue>()
        if (cues == null) return out
        for (cue in cues) {
            if (cue == null || cue.text == null || cue.text.trim().isEmpty()) continue
            out.add(cue)
        }
        return out
    }
}
