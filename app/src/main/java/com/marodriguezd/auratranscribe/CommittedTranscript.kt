package com.marodriguezd.auratranscribe

/** Bounded transcript of finalized captions, with the absolute offset of its first char. */
class CommittedTranscript {
    private val text = StringBuilder()
    private var base: Long = 0

    fun append(piece: String?) {
        if (text.length > 0) text.append(' ')
        text.append(piece)
        val excess = text.length - MAX_CHARS
        if (excess > 0) {
            text.delete(0, excess)
            base += excess
        }
    }

    fun clear() {
        text.setLength(0)
        base = 0
    }

    fun text(): String = text.toString()

    fun length(): Int = text.length

    fun base(): Long = base

    companion object {
        const val MAX_CHARS = 600
    }
}
