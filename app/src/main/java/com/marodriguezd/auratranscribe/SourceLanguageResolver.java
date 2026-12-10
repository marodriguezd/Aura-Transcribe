package com.marodriguezd.auratranscribe;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class SourceLanguageResolver {
    private SourceLanguageResolver() {}

    private static final Set<String> SUPPORTED = new HashSet<>(Arrays.asList(
            "en", "es", "fr", "de", "it", "pt", "ru", "zh", "ja", "ko"));

    private static final Set<String> STOP_EN = tokens(
            "the", "and", "that", "with", "have", "this", "from", "they", "would", "about",
            "there", "their", "what", "which", "when", "your", "will", "can", "just", "because",
            "into", "people", "think", "know", "going", "really", "very", "here", "some", "than",
            "welcome", "back", "hello", "everyone", "today");
    private static final Set<String> STOP_ES = tokens(
            "los", "las", "del", "una", "para", "con", "por", "pero", "como", "esta", "este",
            "esto", "son", "todo", "todos", "fue", "muy", "sin", "sobre", "entre", "cuando",
            "desde", "porque", "nosotros", "tienen", "hace", "donde", "hola", "bienvenidos", "hoy");
    private static final Set<String> STOP_FR = tokens(
            "les", "des", "dans", "pour", "avec", "sur", "pas", "plus", "cette", "sont", "mais",
            "comme", "tout", "tous", "aussi", "fait", "bien", "sans", "entre", "quand", "depuis",
            "parce", "nous", "vous", "ils", "elle", "leurs", "bonjour", "bienvenue");
    private static final Set<String> STOP_DE = tokens(
            "der", "die", "das", "und", "ist", "nicht", "mit", "auf", "sich", "dem", "den", "ein",
            "eine", "als", "auch", "aber", "oder", "wie", "wir", "sind", "war", "wird", "noch",
            "nach", "durch", "wenn", "nur", "hallo", "willkommen", "heute");
    private static final Set<String> STOP_IT = tokens(
            "che", "non", "per", "sono", "della", "delle", "degli", "anche", "questo", "questa",
            "essere", "molto", "hanno", "fatto", "tutto", "tutti", "dalla", "nella", "quando",
            "siamo", "dopo", "prima", "sempre", "ciao", "benvenuti", "oggi");
    private static final Set<String> STOP_PT = tokens(
            "uma", "com", "mais", "mas", "foi", "seus", "suas", "pela", "pelo", "nos", "das",
            "dos", "isso", "muito", "quando", "sobre", "depois", "ainda", "mesmo", "ola", "bem",
            "hoje");
    private static final Set<String> ULTRA_EXCLUSIVE = tokens(
            "the", "and", "that", "with", "this", "from", "they", "welcome", "hello", "everyone",
            "los", "las", "del", "pero", "nosotros", "bienvenidos", "les", "dans", "avec", "cette",
            "bonjour", "der", "und", "nicht", "wir", "della", "degli", "questo", "questa", "sono",
            "muito", "isso", "seus", "pela");

    private static Set<String> tokens(String... words) {
        return new HashSet<>(Arrays.asList(words));
    }

    public static String resolve(String text, String modelLanguageTag) {
        String fromModel = primaryCode(modelLanguageTag);
        return fromModel != null ? fromModel : detectFromText(text);
    }

    public static String resolve(String text, String subtitleSourceTag,
                                 String modelLanguageTag, String sessionMemoryCode) {
        String fromSubtitle = primaryCode(subtitleSourceTag);
        if (fromSubtitle != null) return fromSubtitle;
        String fromModel = primaryCode(modelLanguageTag);
        if (fromModel != null) return fromModel;
        String detected = detectFromTextWithLexicon(text);
        if (detected != null) return detected;
        return sessionMemoryCode != null && hasLetterOrDigit(text) ? sessionMemoryCode : null;
    }

    public static String detectFromTextWithLexicon(String text) {
        String direct = detectFromText(text);
        return direct != null ? direct : detectLatinByStopwords(text);
    }

    public static boolean hasLetterOrDigit(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) return true;
        }
        return false;
    }

    public static String primaryCode(String tag) {
        String primary = SubtitleTranslationTargets.primaryTag(tag);
        return primary != null && SUPPORTED.contains(primary) ? primary : null;
    }

    public static String detectFromText(String text) {
        if (text == null || text.isEmpty()) return null;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        boolean hasKana = false, hasHangul = false, hasCjk = false, hasCyrillic = false;
        boolean sawLatinLetter = false;
        int de = 0, fr = 0, it = 0, pt = 0;
        for (int i = 0; i < lower.length(); ) {
            int cp = lower.codePointAt(i);
            i += Character.charCount(cp);
            if ((cp >= 0x3040 && cp <= 0x309F) || (cp >= 0x30A0 && cp <= 0x30FF)) {
                hasKana = true;
                continue;
            }
            if (cp >= 0xAC00 && cp <= 0xD7AF) {
                hasHangul = true;
                continue;
            }
            if (cp >= 0x4E00 && cp <= 0x9FFF) {
                hasCjk = true;
                continue;
            }
            if (cp >= 0x0400 && cp <= 0x04FF) {
                hasCyrillic = true;
                continue;
            }
            sawLatinLetter |= (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z')
                    || (cp >= 0x00C0 && cp <= 0x024F);
            if (cp == 'ñ' || cp == '¿' || cp == '¡') return "es";
            if (cp == 'ß') return "de";
            if (cp == 'œ') return "fr";
            if (cp == 'ä' || cp == 'ö') de++;
            if (cp == 'â' || cp == 'ê' || cp == 'ë' || cp == 'î' || cp == 'ï'
                    || cp == 'ô' || cp == 'û' || cp == 'ç') fr++;
            if (cp == 'ì' || cp == 'ò' || cp == 'ù') it++;
            if (cp == 'ã' || cp == 'õ') pt++;
        }
        if (hasKana) return "ja";
        if (hasHangul) return "ko";
        if (hasCjk) return "zh";
        if (hasCyrillic) return "ru";
        if (!sawLatinLetter) return null;
        int best = Math.max(Math.max(de, fr), Math.max(it, pt));
        if (best < 1) return null;
        int winners = 0;
        String winLang = null;
        if (de == best) {
            winners++;
            winLang = "de";
        }
        if (fr == best) {
            winners++;
            winLang = "fr";
        }
        if (it == best) {
            winners++;
            winLang = "it";
        }
        if (pt == best) {
            winners++;
            winLang = "pt";
        }
        return winners == 1 ? winLang : null;
    }

    public static String detectLatinByStopwords(String text) {
        if (text == null || text.isEmpty()) return null;
        String[] tokens = text.toLowerCase(java.util.Locale.ROOT).split("[^a-z\\u00C0-\\u024F]+");
        Set<String>[] sets = new Set[] { STOP_EN, STOP_ES, STOP_FR, STOP_DE, STOP_IT, STOP_PT };
        String[] langs = { "en", "es", "fr", "de", "it", "pt" };
        int[] scores = new int[6];
        boolean[] ultraSeen = new boolean[6];
        for (String tok : tokens) {
            if (tok.isEmpty()) continue;
            for (int i = 0; i < 6; i++) {
                if (sets[i].contains(tok)) {
                    scores[i]++;
                    if (ULTRA_EXCLUSIVE.contains(tok)) ultraSeen[i] = true;
                }
            }
        }
        int best = 0;
        for (int s : scores) if (s > best) best = s;
        if (best < 1) return null;
        int winners = 0, winIdx = -1;
        for (int i = 0; i < 6; i++) if (scores[i] == best) { winners++; winIdx = i; }
        return winners == 1 && (best >= 2 || ultraSeen[winIdx]) ? langs[winIdx] : null;
    }
}
