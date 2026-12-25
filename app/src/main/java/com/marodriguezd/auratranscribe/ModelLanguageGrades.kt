package com.marodriguezd.auratranscribe

import android.content.res.Resources
import java.util.Locale

/**
 * Per-language quality grades for the ASR models linked from
 * [ModelsActivity] and offered by the first-run chooser in
 * [MainActivity].
 *
 * Grades are a static, documented judgement for the user's current
 * language, in the style of Handy's per-language model picker — not a
 * live benchmark. They combine two verified facts per model:
 *
 * - which languages the upstream model card says the model supports
 *   (see `docs/ui/model-picker-grades.md` for the sources), and
 * - the model's accuracy class in that language (upstream claims and
 *   Aura's own model descriptions).
 *
 * Grade meaning: A — best accuracy class for the language;
 * B — strong support; C — supported but basic (a small model, or a
 * second-tier locale); F — the language is not supported (including
 * Nemotron's adaptation-ready tier, which needs fine-tuning).
 * A model whose language list was never verified must not get a grade
 * here: omit it rather than invent one.
 */
object ModelLanguageGrades {

    enum class Grade { A, B, C, F, UNKNOWN }

    const val PARAKEET_110M = "parakeet-110m"
    const val CANARY_180M = "canary-180m"
    const val SENSEVOICE = "sensevoice"
    const val WHISPER_SMALL = "whisper-small"
    const val NEMOTRON = "nemotron"
    const val PARAKEET_V3 = "parakeet-v3"
    const val WHISPER_TURBO = "whisper-turbo"
    const val QWEN3_ASR = "qwen3-asr"
    const val COHERE = "cohere"

    private val EUROPEAN_25 = arrayOf(
        "bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de",
        "el", "hu", "it", "lv", "lt", "mt", "pl", "pt", "ro", "ru",
        "sk", "sl", "es", "sv", "uk",
    )

    // Nemotron 3.5: 19 transcription-ready locales, 13 broad-coverage
    // locales, 8 adaptation-ready locales (tokenizer-only, need
    // fine-tuning — graded F, they do not transcribe out of the box).
    private val NEMOTRON_READY = arrayOf(
        "en", "es", "fr", "it", "pt", "nl", "de", "tr", "ru", "ar",
        "hi", "ja", "ko", "vi", "uk",
    )
    private val NEMOTRON_BROAD = arrayOf(
        "pl", "sv", "cs", "no", "da", "bg", "fi", "hr", "sk", "zh",
        "hu", "ro", "et",
    )

    private val QWEN3_LANGUAGES = arrayOf(
        "zh", "en", "yue", "ar", "de", "fr", "es", "pt", "id", "it",
        "ko", "ru", "th", "vi", "ja", "tr", "hi", "ms", "nl", "sv",
        "da", "fi", "pl", "cs", "fil", "fa", "el", "hu", "mk", "ro",
    )

    // Cohere Transcribe 2 Nano: the 14 languages on the upstream card
    // (CohereLabs/cohere-transcribe-2.0-nano), Chinese included.
    private val COHERE_LANGUAGES = arrayOf(
        "en", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "ar",
        "ja", "zh", "vi", "ko",
    )

    private val CANARY_LANGUAGES = arrayOf("en", "de", "es", "fr")

    // SenseVoice Small: Mandarin, Cantonese, English, Japanese, Korean.
    private val SENSEVOICE_LANGUAGES = arrayOf("zh", "yue", "en", "ja", "ko")

    // Approximate size of the one model with no catalog entry: the
    // Turbo left the downloadable catalog (AGENTS.md §9) and only
    // reaches the app as a hand-imported file, so there is no pinned
    // size to derive from. The value only has to keep it the
    // heavyweight it is next to the derived sizes below.
    private const val SIZE_WHISPER_TURBO_BYTES = 845_000_000L

    private val ALL_MODEL_KEYS = arrayOf(
        PARAKEET_110M, CANARY_180M, SENSEVOICE, WHISPER_SMALL, NEMOTRON,
        PARAKEET_V3, WHISPER_TURBO, QWEN3_ASR, COHERE,
    )

    /** Primary subtag of a BCP 47 tag ("es-ES" -> "es"), lower-cased. */
    @JvmStatic
    fun primaryLanguage(languageTag: String?): String {
        if (languageTag == null) return ""
        val tag = languageTag.trim { it <= ' ' }
        if (tag.isEmpty()) return ""
        var cut = tag.indexOf('-')
        if (cut < 0) cut = tag.indexOf('_')
        val primary = (if (cut > 0) tag.substring(0, cut) else tag).lowercase(Locale.ROOT)
        return primary
    }

    private fun contains(langs: Array<String>, primary: String): Boolean = primary in langs

    /** Grade of one model for one language ("es-ES" or "es" both work). */
    @JvmStatic
    fun gradeFor(modelKey: String?, languageTag: String?): Grade {
        if (modelKey == null) return Grade.UNKNOWN
        val lang = primaryLanguage(languageTag)
        if (lang.isEmpty()) return Grade.UNKNOWN
        return when (modelKey) {
            PARAKEET_110M -> if ("en" == lang) Grade.C else Grade.F
            CANARY_180M -> if (contains(CANARY_LANGUAGES, lang)) Grade.B else Grade.F
            SENSEVOICE -> {
                if ("zh" == lang || "yue" == lang) return Grade.B
                if (contains(SENSEVOICE_LANGUAGES, lang)) Grade.C else Grade.F
            }
            WHISPER_SMALL ->
                // Whisper covers 99 languages: every language Aura lets the
                // user pick is supported.
                Grade.B
            NEMOTRON -> {
                if (contains(NEMOTRON_READY, lang)) return Grade.B
                if (contains(NEMOTRON_BROAD, lang)) return Grade.C
                Grade.F
            }
            PARAKEET_V3 -> if (contains(EUROPEAN_25, lang)) Grade.B else Grade.F
            WHISPER_TURBO -> Grade.A
            QWEN3_ASR -> {
                if ("en" == lang || "es" == lang) return Grade.A
                if (contains(QWEN3_LANGUAGES, lang)) Grade.B else Grade.F
            }
            COHERE -> if (contains(COHERE_LANGUAGES, lang)) Grade.A else Grade.F
            else -> Grade.UNKNOWN
        }
    }

    /**
     * Exact download size of a model in bytes, derived from the one
     * pinned table — [ModelDownloadCatalog] — so the sizes here can
     * never diverge from the pinned sizes the downloader checks
     * every download against.
     * The Turbo is not in that catalog (see [SIZE_WHISPER_TURBO_BYTES])
     * and unknown keys sort last.
     */
    @JvmStatic
    fun sizeBytesFor(modelKey: String): Long {
        if (modelKey == WHISPER_TURBO) return SIZE_WHISPER_TURBO_BYTES
        return ModelDownloadCatalog.forKey(modelKey)?.sizeBytes ?: Long.MAX_VALUE
    }

    /** Smallest model that supports the language, or null if none does. */
    @JvmStatic
    fun fastestFor(languageTag: String?): String? {
        var best: String? = null
        for (key in ALL_MODEL_KEYS) {
            val grade = gradeFor(key, languageTag)
            if (grade == Grade.F || grade == Grade.UNKNOWN) continue
            val current = best
            if (current == null || sizeBytesFor(key) < sizeBytesFor(current)) best = key
        }
        return best
    }

    /**
     * Most accurate model for the language. Priority among A-graded models
     * follows Aura's own descriptions: Whisper Turbo is "the most accurate
     * in this list", then Cohere ("highest local accuracy"), then Qwen3
     * ("best in English and Spanish").
     */
    @JvmStatic
    fun mostAccurateFor(languageTag: String?): String? {
        val priority = arrayOf(WHISPER_TURBO, COHERE, QWEN3_ASR)
        for (key in priority) {
            if (gradeFor(key, languageTag) == Grade.A) return key
        }
        return null
    }

    /**
     * Model key for a download-link display name, or null for names
     * that are not a model (the "browse all models" row). The link
     * table in [ModelsActivity] carries its catalog key as an
     * explicit field since the first-run unification, so production
     * code no longer joins through this name mapping; it stays as the
     * pinned reference between the display names and the keys, covered
     * by `ModelLanguageGradesTest`.
     */
    @JvmStatic
    fun keyForLinkName(linkName: String?): String? {
        if (linkName == null) return null
        return when (linkName) {
            "Parakeet TDT 110M" -> PARAKEET_110M
            "Canary 180M Flash" -> CANARY_180M
            "SenseVoice Small" -> SENSEVOICE
            "Whisper Small" -> WHISPER_SMALL
            "Nemotron 3.5 Streaming 0.6B" -> NEMOTRON
            "Parakeet TDT 0.6B v3 Q4" -> PARAKEET_V3
            "Whisper Large-v3-Turbo" -> WHISPER_TURBO
            "Qwen3-ASR 0.6B" -> QWEN3_ASR
            "Cohere Transcribe 2 Nano" -> COHERE
            else -> null
        }
    }

    /**
     * One-line grade label for a model in a language, e.g.
     * "Grade for Spanish: B · Most accurate", or the not-supported text
     * when the model does not cover the language. Null when the model key
     * is unknown, so the caller can hide the line instead of guessing.
     */
    @JvmStatic
    fun formatGradeLine(
        res: Resources?,
        languageTag: String?,
        modelKey: String?,
        recommendedKey: String?,
    ): String? {
        if (res == null || modelKey == null) return null
        val grade = gradeFor(modelKey, languageTag)
        if (grade == Grade.UNKNOWN) return null
        var langName: String? = Locale.forLanguageTag(languageTag ?: "").displayName
        if (langName.isNullOrEmpty()) langName = languageTag
        if (grade == Grade.F) {
            return res.getString(R.string.model_grade_unsupported, langName)
        }
        val line = StringBuilder(
            res.getString(R.string.model_grade_for, langName, grade.name),
        )
        if (modelKey == recommendedKey) {
            line.append(" · ").append(res.getString(R.string.model_badge_recommended))
        }
        if (modelKey == fastestFor(languageTag)) {
            line.append(" · ").append(res.getString(R.string.model_badge_fastest))
        }
        if (modelKey == mostAccurateFor(languageTag)) {
            line.append(" · ").append(res.getString(R.string.model_badge_most_accurate))
        }
        return line.toString()
    }
}
