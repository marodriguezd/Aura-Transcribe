package com.marodriguezd.auratranscribe

import java.util.Arrays
import java.util.Locale

object SubtitleTranslationTargets {
    const val AUTO = "auto"

    @JvmField
    val TAGS: List<String> = Arrays.asList(
        AUTO,
        "en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-PT", "ru-RU",
        "zh-CN", "ja-JP", "ko-KR"
    )

    @JvmField
    val SOURCE_TAGS: List<String> = Arrays.asList(
        AUTO,
        "en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-PT", "ru-RU",
        "zh-CN", "ja-JP", "ko-KR"
    )

    @JvmStatic
    fun isValidSource(tag: String?): Boolean {
        return tag != null && (tag == AUTO || SOURCE_TAGS.contains(tag))
    }

    @JvmStatic
    fun isValid(tag: String?): Boolean {
        return tag != null && (tag == AUTO || TAGS.contains(tag))
    }

    @JvmStatic
    fun languageCode(tag: String?): String? {
        val primary = primaryTag(tag) ?: return null
        return when (primary) {
            "en", "es", "fr", "de", "it", "pt", "ru", "zh", "ja", "ko" -> primary
            else -> null
        }
    }

    @JvmStatic
    fun primaryTag(tag: String?): String? {
        if (tag == null) return null
        val t = tag.trim()
        if (t.isEmpty() || t.equals(AUTO, ignoreCase = true)) return null
        val dash = t.indexOf('-')
        return (if (dash < 0) t else t.substring(0, dash)).lowercase(Locale.ROOT)
    }
}
