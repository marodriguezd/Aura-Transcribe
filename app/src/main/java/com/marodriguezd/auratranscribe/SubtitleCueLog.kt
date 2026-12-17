package com.marodriguezd.auratranscribe

import java.util.ArrayDeque
import java.util.ArrayList

/**
 * Bounded in-memory log of the finalized captions of one live-subtitle
 * session, kept only so the session can be exported as .srt when it ends.
 *
 * The native callback (`onSubtitleText`) carries no timestamps, so
 * a cue's start is the moment its finalized text was committed in the
 * service, relative to the session start — honest to the second, not
 * sample-accurate. A cue's end is the next cue's start; the last cue ends at
 * the session end, with a [MIN_CUE_DURATION_MS] floor so a caption
 * committed in the final instant still shows. When the cap is reached the
 * oldest cues are dropped (their absolute offsets are kept, so the surviving
 * cues still line up with the session timeline).
 */
class SubtitleCueLog {

    private class Entry(val startMs: Long, val text: String)

    private val entries = ArrayDeque<Entry>()

    /** Records one finalized caption at [atMs] into the session. */
    @Synchronized
    fun add(atMs: Long, text: String?) {
        if (text == null || text.trim().isEmpty()) return
        entries.addLast(Entry(Math.max(0L, atMs), text.trim()))
        while (entries.size > MAX_CUES) entries.removeFirst()
    }

    @Synchronized
    fun isEmpty(): Boolean = entries.isEmpty()

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clear() {
        entries.clear()
    }

    /**
     * Builds the session's cues: each entry ends where the next one starts,
     * and the last one ends at [sessionEndMs] (never before
     * `start + MIN_CUE_DURATION_MS`).
     */
    @Synchronized
    fun buildCues(sessionEndMs: Long): List<SrtFormatter.Cue> {
        val cues = ArrayList<SrtFormatter.Cue>(entries.size)
        var previous: Entry? = null
        for (entry in entries) {
            val prev = previous
            if (prev != null) {
                cues.add(
                    SrtFormatter.Cue(
                        prev.startMs,
                        Math.max(prev.startMs + 1L, entry.startMs), prev.text
                    )
                )
            }
            previous = entry
        }
        val prev = previous
        if (prev != null) {
            val end = Math.max(sessionEndMs, prev.startMs + MIN_CUE_DURATION_MS)
            cues.add(SrtFormatter.Cue(prev.startMs, end, prev.text))
        }
        return cues
    }

    companion object {
        const val MAX_CUES = 500
        const val MIN_CUE_DURATION_MS = 1000L
    }
}
