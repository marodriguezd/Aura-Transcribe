package com.marodriguezd.auratranscribe;

import android.content.res.Resources;

import java.util.Arrays;
import java.util.Locale;

/**
 * Per-language quality grades for the ASR models linked from
 * {@link ModelsActivity} and offered by the first-run chooser in
 * {@link MainActivity}.
 *
 * <p>Grades are a static, documented judgement for the user's current
 * language, in the style of Handy's per-language model picker — not a
 * live benchmark. They combine two verified facts per model:
 *
 * <ul>
 *   <li>which languages the upstream model card says the model supports
 *       (see {@code docs/ui/model-picker-grades.md} for the sources), and</li>
 *   <li>the model's accuracy class in that language (upstream claims and
 *       Aura's own model descriptions).</li>
 * </ul>
 *
 * <p>Grade meaning: A — best accuracy class for the language;
 * B — strong support; C — supported but basic (a small model, or a
 * second-tier locale); F — the language is not supported (including
 * Nemotron's adaptation-ready tier, which needs fine-tuning).
 * A model whose language list was never verified must not get a grade
 * here: omit it rather than invent one.
 */
public final class ModelLanguageGrades {

    public enum Grade { A, B, C, F, UNKNOWN }

    public static final String PARAKEET_110M = "parakeet-110m";
    public static final String CANARY_180M = "canary-180m";
    public static final String SENSEVOICE = "sensevoice";
    public static final String WHISPER_SMALL = "whisper-small";
    public static final String NEMOTRON = "nemotron";
    public static final String PARAKEET_V3 = "parakeet-v3";
    public static final String WHISPER_TURBO = "whisper-turbo";
    public static final String QWEN3_ASR = "qwen3-asr";
    public static final String COHERE = "cohere";

    private static final String[] EUROPEAN_25 = {
            "bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de",
            "el", "hu", "it", "lv", "lt", "mt", "pl", "pt", "ro", "ru",
            "sk", "sl", "es", "sv", "uk",
    };

    // Nemotron 3.5: 19 transcription-ready locales, 13 broad-coverage
    // locales, 8 adaptation-ready locales (tokenizer-only, need
    // fine-tuning — graded F, they do not transcribe out of the box).
    private static final String[] NEMOTRON_READY = {
            "en", "es", "fr", "it", "pt", "nl", "de", "tr", "ru", "ar",
            "hi", "ja", "ko", "vi", "uk",
    };
    private static final String[] NEMOTRON_BROAD = {
            "pl", "sv", "cs", "no", "da", "bg", "fi", "hr", "sk", "zh",
            "hu", "ro", "et",
    };

    private static final String[] QWEN3_LANGUAGES = {
            "zh", "en", "yue", "ar", "de", "fr", "es", "pt", "id", "it",
            "ko", "ru", "th", "vi", "ja", "tr", "hi", "ms", "nl", "sv",
            "da", "fi", "pl", "cs", "fil", "fa", "el", "hu", "mk", "ro",
    };

    private static final String[] COHERE_LANGUAGES = {
            "en", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "ar",
            "ja", "zh", "vi", "ko",
    };

    private static final String[] CANARY_LANGUAGES = { "en", "de", "es", "fr" };

    // SenseVoice Small: Mandarin, Cantonese, English, Japanese, Korean.
    private static final String[] SENSEVOICE_LANGUAGES = { "zh", "yue", "en", "ja", "ko" };

    // Approximate download sizes in MB, used only to pick the smallest
    // (usually fastest on a phone) model that supports a language.
    private static final int SIZE_PARAKEET_110M = 135;
    private static final int SIZE_CANARY_180M = 210;
    private static final int SIZE_SENSEVOICE = 241;
    private static final int SIZE_WHISPER_SMALL = 257;
    private static final int SIZE_PARAKEET_V3 = 485;
    private static final int SIZE_NEMOTRON = 496;
    private static final int SIZE_WHISPER_TURBO = 845;
    private static final int SIZE_QWEN3_ASR = 850;
    private static final int SIZE_COHERE = 1600;

    private static final String[] ALL_MODEL_KEYS = {
            PARAKEET_110M, CANARY_180M, SENSEVOICE, WHISPER_SMALL, NEMOTRON,
            PARAKEET_V3, WHISPER_TURBO, QWEN3_ASR, COHERE,
    };

    private ModelLanguageGrades() { }

    /** Primary subtag of a BCP 47 tag ("es-ES" -> "es"), lower-cased. */
    public static String primaryLanguage(String languageTag) {
        if (languageTag == null) return "";
        String tag = languageTag.trim();
        if (tag.isEmpty()) return "";
        int cut = tag.indexOf('-');
        if (cut < 0) cut = tag.indexOf('_');
        String primary = (cut > 0 ? tag.substring(0, cut) : tag).toLowerCase(Locale.ROOT);
        return primary;
    }

    private static boolean contains(String[] langs, String primary) {
        return Arrays.asList(langs).contains(primary);
    }

    /** Grade of one model for one language ("es-ES" or "es" both work). */
    public static Grade gradeFor(String modelKey, String languageTag) {
        if (modelKey == null) return Grade.UNKNOWN;
        String lang = primaryLanguage(languageTag);
        if (lang.isEmpty()) return Grade.UNKNOWN;
        switch (modelKey) {
            case PARAKEET_110M:
                return "en".equals(lang) ? Grade.C : Grade.F;
            case CANARY_180M:
                return contains(CANARY_LANGUAGES, lang) ? Grade.B : Grade.F;
            case SENSEVOICE:
                if ("zh".equals(lang) || "yue".equals(lang)) return Grade.B;
                return contains(SENSEVOICE_LANGUAGES, lang) ? Grade.C : Grade.F;
            case WHISPER_SMALL:
                // Whisper covers 99 languages: every language Aura lets the
                // user pick is supported.
                return Grade.B;
            case NEMOTRON:
                if (contains(NEMOTRON_READY, lang)) return Grade.B;
                if (contains(NEMOTRON_BROAD, lang)) return Grade.C;
                return Grade.F;
            case PARAKEET_V3:
                return contains(EUROPEAN_25, lang) ? Grade.B : Grade.F;
            case WHISPER_TURBO:
                return Grade.A;
            case QWEN3_ASR:
                if ("en".equals(lang) || "es".equals(lang)) return Grade.A;
                return contains(QWEN3_LANGUAGES, lang) ? Grade.B : Grade.F;
            case COHERE:
                return contains(COHERE_LANGUAGES, lang) ? Grade.A : Grade.F;
            default:
                return Grade.UNKNOWN;
        }
    }

    private static int sizeMbFor(String modelKey) {
        switch (modelKey) {
            case PARAKEET_110M: return SIZE_PARAKEET_110M;
            case CANARY_180M: return SIZE_CANARY_180M;
            case SENSEVOICE: return SIZE_SENSEVOICE;
            case WHISPER_SMALL: return SIZE_WHISPER_SMALL;
            case PARAKEET_V3: return SIZE_PARAKEET_V3;
            case NEMOTRON: return SIZE_NEMOTRON;
            case WHISPER_TURBO: return SIZE_WHISPER_TURBO;
            case QWEN3_ASR: return SIZE_QWEN3_ASR;
            case COHERE: return SIZE_COHERE;
            default: return Integer.MAX_VALUE;
        }
    }

    /** Smallest model that supports the language, or null if none does. */
    public static String fastestFor(String languageTag) {
        String best = null;
        for (String key : ALL_MODEL_KEYS) {
            Grade grade = gradeFor(key, languageTag);
            if (grade == Grade.F || grade == Grade.UNKNOWN) continue;
            if (best == null || sizeMbFor(key) < sizeMbFor(best)) best = key;
        }
        return best;
    }

    /**
     * Most accurate model for the language. Priority among A-graded models
     * follows Aura's own descriptions: Whisper Turbo is "the most accurate
     * in this list", then Cohere ("highest local accuracy"), then Qwen3
     * ("best in English and Spanish").
     */
    public static String mostAccurateFor(String languageTag) {
        String[] priority = { WHISPER_TURBO, COHERE, QWEN3_ASR };
        for (String key : priority) {
            if (gradeFor(key, languageTag) == Grade.A) return key;
        }
        return null;
    }

    /**
     * Model key for a download-link display name, or null for names
     * that are not a model (the "browse all models" row). The link
     * table in {@code ModelsActivity} carries its catalog key as an
     * explicit field since the first-run unification, so production
     * code no longer joins through this name mapping; it stays as the
     * pinned reference between the display names and the keys, covered
     * by {@code ModelLanguageGradesTest}.
     */
    public static String keyForLinkName(String linkName) {
        if (linkName == null) return null;
        switch (linkName) {
            case "Parakeet TDT 110M": return PARAKEET_110M;
            case "Canary 180M Flash": return CANARY_180M;
            case "SenseVoice Small": return SENSEVOICE;
            case "Whisper Small": return WHISPER_SMALL;
            case "Nemotron 3.5 Streaming 0.6B": return NEMOTRON;
            case "Parakeet TDT 0.6B v3 Q4": return PARAKEET_V3;
            case "Whisper Large-v3-Turbo": return WHISPER_TURBO;
            case "Qwen3-ASR 0.6B": return QWEN3_ASR;
            case "Cohere Transcribe 03-2026": return COHERE;
            default: return null;
        }
    }

    /**
     * One-line grade label for a model in a language, e.g.
     * "Grade for Spanish: B · Most accurate", or the not-supported text
     * when the model does not cover the language. Null when the model key
     * is unknown, so the caller can hide the line instead of guessing.
     */
    public static String formatGradeLine(Resources res, String languageTag,
                                         String modelKey, String recommendedKey) {
        if (res == null || modelKey == null) return null;
        Grade grade = gradeFor(modelKey, languageTag);
        if (grade == Grade.UNKNOWN) return null;
        String langName = Locale.forLanguageTag(languageTag == null ? "" : languageTag)
                .getDisplayName();
        if (langName == null || langName.isEmpty()) langName = languageTag;
        if (grade == Grade.F) {
            return res.getString(R.string.model_grade_unsupported, langName);
        }
        StringBuilder line = new StringBuilder(
                res.getString(R.string.model_grade_for, langName, grade.name()));
        if (modelKey.equals(recommendedKey)) {
            line.append(" · ").append(res.getString(R.string.model_badge_recommended));
        }
        if (modelKey.equals(fastestFor(languageTag))) {
            line.append(" · ").append(res.getString(R.string.model_badge_fastest));
        }
        if (modelKey.equals(mostAccurateFor(languageTag))) {
            line.append(" · ").append(res.getString(R.string.model_badge_most_accurate));
        }
        return line.toString();
    }
}
