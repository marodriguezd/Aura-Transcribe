package com.marodriguezd.auratranscribe

class SubtitleDisplayStabilizer {
    var previousPartialHypothesis = ""
        private set
    var lockedPrefix = ""
        private set
    private var lastAgreedPrefix = ""
    var agreementCount = 0
        private set
    var firstVisibleCharOffset = 0
        private set
    var firstVisibleSegmentId = 0L
        private set
    private var maxSegmentId = 0L

    val scrolledOffSegments: MutableSet<Long> = LinkedHashSet()

    fun stabilize(candidate: String?): String {
        val input = candidate ?: ""
        if (previousPartialHypothesis.isEmpty()) {
            previousPartialHypothesis = input
            return input
        }
        val lcp = if (isCjkDominant(previousPartialHypothesis) && isCjkDominant(input)) {
            longestCommonPrefix(previousPartialHypothesis, input)
        } else {
            longestCommonWordPrefix(previousPartialHypothesis, input)
        }
        if (lcp.isNotEmpty() && lcp.length > lockedPrefix.length) {
            agreementCount = if (lcp == lastAgreedPrefix) agreementCount + 1 else 1
            lastAgreedPrefix = lcp
            if (agreementCount >= 2) {
                lockedPrefix = lcp
                agreementCount = 0
            }
        } else if (lcp == lockedPrefix && lockedPrefix.isNotEmpty()) {
            lastAgreedPrefix = lcp
        }
        var result = input
        if (lockedPrefix.isNotEmpty()) {
            val common = commonPrefixLength(input, lockedPrefix)
            val keepsLockedPrefix = input.startsWith(lockedPrefix) ||
                common * 5 >= lockedPrefix.length * 3
            if (keepsLockedPrefix) result = mergeLockedPrefixWithCandidate(lockedPrefix, input)
        }
        previousPartialHypothesis = input
        return result
    }

    fun resetUtterance() {
        previousPartialHypothesis = ""
        lockedPrefix = ""
        lastAgreedPrefix = ""
        agreementCount = 0
    }

    fun stabilizePartial(candidate: String?): String = stabilize(candidate)

    fun update(candidate: String?): String = stabilize(candidate)

    fun process(candidate: String?): String = stabilize(candidate)

    fun apply(candidate: String?): String = stabilize(candidate)

    fun reset() {
        resetUtterance()
    }

    fun registerSegment(segmentId: Long) {
        if (segmentId > maxSegmentId) maxSegmentId = segmentId
    }

    fun nextSegmentId(): Long {
        maxSegmentId += 1
        return maxSegmentId
    }

    fun advanceFirstVisibleSegmentIndex(candidate: Int) {
        advanceFirstVisibleSegment(candidate.toLong())
    }

    fun advanceFirstVisibleSegment(candidate: Long) {
        if (candidate > firstVisibleSegmentId) firstVisibleSegmentId = candidate
    }

    fun advanceFirstVisibleCharOffset(candidate: Int) {
        if (candidate > firstVisibleCharOffset) firstVisibleCharOffset = candidate
    }

    fun getFirstVisibleSegmentIndex(): Int = firstVisibleSegmentId.toInt()

    fun markScrolledOff(segmentId: Long) {
        scrolledOffSegments.add(segmentId)
    }

    fun isScrolledOff(segmentId: Long): Boolean = scrolledOffSegments.contains(segmentId)

    fun resetWindow() {
        firstVisibleSegmentId = 0L
        maxSegmentId = 0L
        firstVisibleCharOffset = 0
        scrolledOffSegments.clear()
    }

    companion object {

        @JvmStatic
        fun commonPrefixLength(a: String?, b: String?): Int {
            if (a == null || b == null) return 0
            val n = Math.min(a.length, b.length)
            var i = 0
            while (i < n && a[i] == b[i]) i++
            while (i > 0 && Character.isWhitespace(a[i - 1])) i--
            return i
        }

        @JvmStatic
        fun longestCommonPrefix(a: String?, b: String?): String {
            if (a == null || b == null) return ""
            val n = Math.min(a.length, b.length)
            var i = 0
            while (i < n && a[i] == b[i]) i++
            return a.substring(0, i)
        }

        @JvmStatic
        fun longestCommonWordPrefix(a: String?, b: String?): String {
            if (a == null || b == null) return ""
            val ta = a.trim()
            val tb = b.trim()
            if (ta.isEmpty() || tb.isEmpty()) return ""
            val wa = ta.split(Regex("\\s+"))
            val wb = tb.split(Regex("\\s+"))
            val sb = StringBuilder()
            var i = 0
            val n = Math.min(wa.size, wb.size)
            while (i < n && wa[i] == wb[i]) {
                if (sb.length > 0) sb.append(' ')
                sb.append(wa[i])
                i++
            }
            return sb.toString()
        }

        @JvmStatic
        fun mergeLockedPrefixWithCandidate(lockedPrefix: String?, candidate: String?): String {
            if (lockedPrefix.isNullOrEmpty()) return candidate ?: ""
            val input = candidate ?: ""
            if (input.startsWith(lockedPrefix)) {
                return lockedPrefix + input.substring(lockedPrefix.length)
            }
            if (isCjkDominant(lockedPrefix) && isCjkDominant(input)) {
                return if (input.length >= lockedPrefix.length) {
                    lockedPrefix + input.substring(lockedPrefix.length)
                } else {
                    lockedPrefix
                }
            }
            val trimmedPrefix = lockedPrefix.trim()
            if (trimmedPrefix.isEmpty()) return input
            val trimmedCandidate = input.trim()
            if (trimmedCandidate.isEmpty()) return lockedPrefix
            val lockedWords = trimmedPrefix.split(Regex("\\s+"))
            val candWords = trimmedCandidate.split(Regex("\\s+"))
            if (candWords.size <= lockedWords.size) return lockedPrefix
            val sb = StringBuilder(trimmedPrefix)
            for (i in lockedWords.size until candWords.size) sb.append(' ').append(candWords[i])
            return sb.toString()
        }

        @JvmStatic
        fun isCjkDominant(s: String?): Boolean {
            if (s.isNullOrEmpty()) return false
            var cjk = 0
            var total = 0
            for (c in s) {
                if (Character.isWhitespace(c)) continue
                total++
                if ((c >= '\u4E00' && c <= '\u9FFF') || (c >= '\u3040' && c <= '\u30FF') ||
                    (c >= '\uAC00' && c <= '\uD7AF') || (c >= '\u3400' && c <= '\u4DBF')
                ) {
                    cjk++
                }
            }
            return total > 0 && cjk * 2 >= total
        }

        @JvmStatic
        fun withPartialAlpha(baseTextColor: Int): Int {
            val alpha = ((baseTextColor ushr 24) and 0xFF) * 191 / 255
            return (baseTextColor and 0x00FFFFFF) or (alpha shl 24)
        }
    }
}
