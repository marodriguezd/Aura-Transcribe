package com.marodriguezd.auratranscribe

import java.util.LinkedHashMap

class SubtitleContextWindow {

    var lastFinalSource = ""
        private set
    var lastFinalTranslated: String? = null
        private set
    var lastSourceLang: String? = null
        private set
    var lastTimestampMs = 0L
        private set

    private val cache: LinkedHashMap<String, String?> = LruCache()

    private class LruCache : LinkedHashMap<String, String?>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, String?>
        ): Boolean {
            return size > CACHE_CAPACITY
        }
    }

    fun recordFinal(source: String?, translated: String?, sourceLang: String?, nowMs: Long) {
        val s = source ?: ""
        lastFinalSource = if (s.length > MAX_PREVIOUS_SOURCE_CHARS) {
            s.substring(0, MAX_PREVIOUS_SOURCE_CHARS)
        } else {
            s
        }
        lastFinalTranslated = translated
        lastSourceLang = sourceLang
        lastTimestampMs = nowMs
    }

    fun reset() {
        lastFinalSource = ""
        lastFinalTranslated = null
        lastSourceLang = null
        lastTimestampMs = 0L
    }

    fun hasValidContext(sourceLang: String?, nowMs: Long): Boolean {
        return lastFinalSource.isNotEmpty() && lastSourceLang != null &&
            lastSourceLang == sourceLang && nowMs - lastTimestampMs <= CONTEXT_EXPIRY_MS
    }

    fun effectiveContextPrefix(sourceLang: String?, nowMs: Long): String {
        return if (hasValidContext(sourceLang, nowMs)) lastFinalSource else ""
    }

    fun buildPayload(currentSource: String?, sourceLang: String?, nowMs: Long): String {
        val s = currentSource ?: ""
        return if (hasValidContext(sourceLang, nowMs) && lastFinalSource.isNotEmpty()) {
            lastFinalSource + "\n" + s
        } else {
            s
        }
    }

    fun extractTranslated(rawTranslated: String?): String {
        if (rawTranslated == null) return ""
        val idx = rawTranslated.lastIndexOf('\n')
        if (idx >= 0) return rawTranslated.substring(idx + 1).trim()
        val last = lastFinalTranslated
        if (last == null || last.isEmpty() || !rawTranslated.startsWith(last)) {
            return rawTranslated.trim()
        }
        val rest = rawTranslated.substring(last.length)
        var i = 0
        while (i < rest.length &&
            (Character.isWhitespace(rest[i]) || isPunctuation(rest[i]))
        ) {
            i++
        }
        return rest.substring(i).trim()
    }

    fun getCached(
        sourceLang: String?,
        targetLang: String?,
        contextPrefix: String?,
        sourceText: String?
    ): String? {
        return cache[cacheKey(sourceLang, targetLang, contextPrefix, sourceText)]
    }

    fun putCached(
        sourceLang: String?,
        targetLang: String?,
        contextPrefix: String?,
        sourceText: String?,
        translated: String?
    ) {
        cache[cacheKey(sourceLang, targetLang, contextPrefix, sourceText)] = translated
    }

    fun clearCache() {
        cache.clear()
    }

    fun cacheSize(): Int = cache.size

    companion object {
        const val MAX_PREVIOUS_SOURCE_CHARS = 60
        const val CONTEXT_EXPIRY_MS = 6_000L
        const val CACHE_CAPACITY = 64

        @JvmStatic
        fun cacheKey(
            sourceLang: String?,
            targetLang: String?,
            contextPrefix: String?,
            sourceText: String?
        ): String {
            return orEmpty(sourceLang) + ":" + orEmpty(targetLang) +
                "|" + orEmpty(contextPrefix) + "|" + orEmpty(sourceText)
        }

        private fun orEmpty(value: String?): String = value ?: ""

        private fun isPunctuation(c: Char): Boolean {
            return when (c) {
                '.', ',', '!', '?', ';', ':',
                '。', '，', '、', '！', '？', '：', '；', '…' -> true
                else -> false
            }
        }
    }
}
