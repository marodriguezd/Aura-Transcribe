package com.marodriguezd.auratranscribe

object ReasoningOutput {

    private const val OPEN_TAG = "<think>"
    private const val CLOSE_TAG = "</think>"

    @JvmStatic
    fun stripThinkBlocks(input: String): String {
        val lower = input.lowercase(java.util.Locale.ROOT)
        val openTag = OPEN_TAG
        val closeTag = CLOSE_TAG

        if (!lower.contains(openTag) && !lower.contains(closeTag)) return input

        val out = StringBuilder(input.length)
        var cursor = 0

        val firstClose = lower.indexOf(closeTag)
        if (firstClose >= 0) {
            val firstOpen = lower.indexOf(openTag)
            if (firstOpen < 0 || firstClose < firstOpen) cursor = firstClose + closeTag.length
        }

        while (cursor < input.length) {
            val openIdx = lower.indexOf(openTag, cursor)
            if (openIdx >= 0) {
                out.append(input, cursor, openIdx)
                val afterOpen = openIdx + openTag.length
                val closeIdx = lower.indexOf(closeTag, afterOpen)
                if (closeIdx >= 0) {
                    cursor = closeIdx + closeTag.length
                } else {
                    break
                }
            } else {
                out.append(input, cursor, input.length)
                break
            }
        }
        return out.toString()
    }
}
