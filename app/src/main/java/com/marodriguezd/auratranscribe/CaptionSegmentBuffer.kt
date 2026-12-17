package com.marodriguezd.auratranscribe

import java.util.ArrayDeque

/** Bounded history of rendered caption segments plus the display window start. */
class CaptionSegmentBuffer {

    private class Segment(val shown: String?, val finalText: Boolean)

    private val segments = ArrayDeque<Segment>()
    private var windowStart = 0

    fun add(shown: String?, finalText: Boolean) {
        segments.addLast(Segment(shown, finalText))
        while (segments.size > MAX_SEGMENTS) {
            val first = segments.peekFirst()
            if (first != null && !first.finalText) break
            val removed = segments.removeFirst()
            if (removed != null && removed.shown != null) {
                windowStart = Math.max(0, windowStart - removed.shown.length - 1)
            }
        }
    }

    fun clear() {
        segments.clear()
        windowStart = 0
    }

    fun text(): String {
        val out = StringBuilder()
        for (s in segments) out.append(s.shown).append(' ')
        return out.toString()
    }

    fun windowStart(): Int = windowStart

    fun setWindowStart(start: Int) {
        windowStart = start
    }

    companion object {
        const val MAX_SEGMENTS = 24
    }
}
