package com.marodriguezd.auratranscribe

internal object SubtitleTextMetrics {

    @JvmStatic
    fun hasMeaningfulGrowth(current: String?, previous: String?): Boolean {
        if (previous == null || previous.trim().isEmpty()) return true
        if (current == null || current.trim().isEmpty()) return false
        if (endsWithPunctuation(current) && !endsWithPunctuation(previous)) return true
        if (countCjk(current) - countCjk(previous) >= 2) return true
        return current.trim().split(Regex("\\s+")).size >
            previous.trim().split(Regex("\\s+")).size
    }

    @JvmStatic
    fun countCjk(s: String): Int {
        var n = 0
        for (c in s) {
            if ((c >= '\u4E00' && c <= '\u9FFF') || (c >= '\u3040' && c <= '\u30FF') ||
                (c >= '\uAC00' && c <= '\uD7AF')
            ) {
                n++
            }
        }
        return n
    }

    @JvmStatic
    fun endsWithPunctuation(s: String?): Boolean {
        if (s == null) return false
        val t = s.trim()
        return t.isNotEmpty() && "，。！？、；：,.!?;".indexOf(t[t.length - 1]) >= 0
    }

    @JvmStatic
    fun isPunctuationOnly(text: String): Boolean {
        val t = text.trim()
        for (c in t) if (Character.isLetterOrDigit(c)) return false
        return true
    }
}
