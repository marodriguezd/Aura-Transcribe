package com.marodriguezd.auratranscribe;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class SubtitleTranslationTargets {
    public static final String AUTO = "auto";

    public static final List<String> TAGS = Arrays.asList(
            AUTO,
            "en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-PT", "ru-RU");

    public static final List<String> SOURCE_TAGS = Arrays.asList(
            AUTO,
            "en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-PT", "ru-RU",
            "zh-CN", "ja-JP", "ko-KR");

    public static boolean isValidSource(String tag) {
        return tag != null && (tag.equals(AUTO) || SOURCE_TAGS.contains(tag));
    }

    private SubtitleTranslationTargets() {}

    public static boolean isValid(String tag) {
        return tag != null && (tag.equals(AUTO) || TAGS.contains(tag));
    }

    public static String languageCode(String tag) {
        String primary = primaryTag(tag);
        if (primary == null) return null;
        switch (primary) {
            case "en": case "es": case "fr": case "de": case "it": case "pt":
            case "ru":
                return primary;
            default:
                return null;
        }
    }

    public static String primaryTag(String tag) {
        if (tag == null) return null;
        String t = tag.trim();
        if (t.isEmpty() || t.equalsIgnoreCase(AUTO)) return null;
        int dash = t.indexOf('-');
        return (dash < 0 ? t : t.substring(0, dash)).toLowerCase(Locale.ROOT);
    }
}
