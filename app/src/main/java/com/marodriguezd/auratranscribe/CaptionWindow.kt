package com.marodriguezd.auratranscribe

/** Offset math for the visible caption window. */
internal object CaptionWindow {

    @JvmStatic
    fun clamp(offset: Long, length: Int): Int {
        return Math.max(0L, Math.min(offset, length.toLong())).toInt()
    }

    @JvmStatic
    fun skipSpaces(text: String, start: Int): Int {
        var index = start
        while (index < text.length && text[index] == ' ') index++
        return index
    }

    @JvmStatic
    fun visibleStart(text: String, start: Int): Int {
        return skipSpaces(text, clamp(start.toLong(), text.length))
    }

    @JvmStatic
    fun tailIndex(tailStart: Int, windowStart: Int): Int {
        val index = tailStart - windowStart
        return if (index < 0) -1 else index
    }

    @JvmStatic
    fun advance(start: Int, cut: Int, length: Int): Int {
        return Math.min(length, start + cut)
    }
}
