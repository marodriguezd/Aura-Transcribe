package com.marodriguezd.auratranscribe.ui.recognize

import java.util.Locale

/**
 * The dictation popup's language tag (§3.11: the header carries
 * the state word and a language tag on the status-pill surface).
 * The design prescribes the seat, not the content rule; the rule
 * here mirrors the engine's own language prior (§8.1): the pinned
 * model language first, then the device-language prior, then the
 * device's current language — the first concrete value wins,
 * where the markers' `auto` (and any blank) names no language.
 *
 * The label is the language's own name for itself (the endonym,
 * first letter capitalised), the way language pickers name their
 * entries; a code no locale knows falls back to the upper-cased
 * code, and when no source names a language at all the tag is
 * absent rather than invented.
 */
object RecognizeLanguageTag {

    fun label(
        modelLanguage: String?,
        deviceLanguage: String?,
        defaultLanguage: String?,
    ): String? {
        val code = listOf(modelLanguage, deviceLanguage, defaultLanguage)
            .firstNotNullOfOrNull { concreteCode(it) }
            ?: return null
        val locale = Locale.forLanguageTag(code)
        val endonym = locale.getDisplayLanguage(locale)
        return if (endonym.isEmpty() || endonym.equals(code, ignoreCase = true)) {
            code.uppercase()
        } else {
            endonym.replaceFirstChar { it.uppercase() }
        }
    }

    /** The language code a marker value names, or null when the
     * value names none (`auto`, blank, absent). Region and script
     * suffixes are dropped: the tag names the language. */
    private fun concreteCode(value: String?): String? {
        val trimmed = value?.trim()?.lowercase().orEmpty()
        if (trimmed.isEmpty() || trimmed == "auto") return null
        return trimmed.substringBefore('-').substringBefore('_')
            .takeIf { it.isNotEmpty() }
    }
}
