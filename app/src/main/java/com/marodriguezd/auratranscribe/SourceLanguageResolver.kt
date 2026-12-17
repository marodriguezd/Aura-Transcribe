package com.marodriguezd.auratranscribe

import java.util.Arrays
import java.util.HashSet
import java.util.Locale

object SourceLanguageResolver {

    private val SUPPORTED: Set<String> = HashSet(
        Arrays.asList(
            "en", "es", "fr", "de", "it", "pt", "ru", "zh", "ja", "ko"
        )
    )

    private val STOP_EN: Set<String> = tokens(
        "the", "and", "that", "with", "have", "this", "from", "they", "would", "about",
        "there", "their", "what", "which", "when", "your", "will", "can", "just", "because",
        "into", "people", "think", "know", "going", "really", "very", "here", "some", "than",
        "welcome", "back", "hello", "everyone", "today"
    )
    private val STOP_ES: Set<String> = tokens(
        "los", "las", "del", "una", "para", "con", "por", "pero", "como", "esta", "este",
        "esto", "son", "todo", "todos", "fue", "muy", "sin", "sobre", "entre", "cuando",
        "desde", "porque", "nosotros", "tienen", "hace", "donde", "hola", "bienvenidos", "hoy"
    )
    private val STOP_FR: Set<String> = tokens(
        "les", "des", "dans", "pour", "avec", "sur", "pas", "plus", "cette", "sont", "mais",
        "comme", "tout", "tous", "aussi", "fait", "bien", "sans", "entre", "quand", "depuis",
        "parce", "nous", "vous", "ils", "elle", "leurs", "bonjour", "bienvenue"
    )
    private val STOP_DE: Set<String> = tokens(
        "der", "die", "das", "und", "ist", "nicht", "mit", "auf", "sich", "dem", "den", "ein",
        "eine", "als", "auch", "aber", "oder", "wie", "wir", "sind", "war", "wird", "noch",
        "nach", "durch", "wenn", "nur", "hallo", "willkommen", "heute"
    )
    private val STOP_IT: Set<String> = tokens(
        "che", "non", "per", "sono", "della", "delle", "degli", "anche", "questo", "questa",
        "essere", "molto", "hanno", "fatto", "tutto", "tutti", "dalla", "nella", "quando",
        "siamo", "dopo", "prima", "sempre", "ciao", "benvenuti", "oggi"
    )
    private val STOP_PT: Set<String> = tokens(
        "uma", "com", "mais", "mas", "foi", "seus", "suas", "pela", "pelo", "nos", "das",
        "dos", "isso", "muito", "quando", "sobre", "depois", "ainda", "mesmo", "ola", "bem",
        "hoje"
    )
    private val ULTRA_EXCLUSIVE: Set<String> = tokens(
        "the", "and", "that", "with", "this", "from", "they", "welcome", "hello", "everyone",
        "los", "las", "del", "pero", "nosotros", "bienvenidos", "les", "dans", "avec", "cette",
        "bonjour", "der", "und", "nicht", "wir", "della", "degli", "questo", "questa", "sono",
        "muito", "isso", "seus", "pela"
    )

    private fun tokens(vararg words: String): Set<String> {
        return HashSet(Arrays.asList(*words))
    }

    @JvmStatic
    fun resolve(text: String?, modelLanguageTag: String?): String? {
        val fromModel = primaryCode(modelLanguageTag)
        return fromModel ?: detectFromText(text)
    }

    @JvmStatic
    fun resolve(
        text: String?,
        subtitleSourceTag: String?,
        modelLanguageTag: String?,
        sessionMemoryCode: String?
    ): String? {
        val fromSubtitle = primaryCode(subtitleSourceTag)
        if (fromSubtitle != null) return fromSubtitle
        val fromModel = primaryCode(modelLanguageTag)
        if (fromModel != null) return fromModel
        val detected = detectFromTextWithLexicon(text)
        if (detected != null) return detected
        return if (sessionMemoryCode != null && hasLetterOrDigit(text)) sessionMemoryCode else null
    }

    @JvmStatic
    fun detectFromTextWithLexicon(text: String?): String? {
        val direct = detectFromText(text)
        return direct ?: detectLatinByStopwords(text)
    }

    @JvmStatic
    fun hasLetterOrDigit(text: String?): Boolean {
        if (text == null) return false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isLetterOrDigit(cp)) return true
        }
        return false
    }

    @JvmStatic
    fun primaryCode(tag: String?): String? {
        val primary = SubtitleTranslationTargets.primaryTag(tag)
        return if (primary != null && SUPPORTED.contains(primary)) primary else null
    }

    @JvmStatic
    fun detectFromText(text: String?): String? {
        if (text == null || text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)
        var hasKana = false
        var hasHangul = false
        var hasCjk = false
        var hasCyrillic = false
        var sawLatinLetter = false
        var de = 0
        var fr = 0
        var it = 0
        var pt = 0
        var i = 0
        while (i < lower.length) {
            val cp = lower.codePointAt(i)
            i += Character.charCount(cp)
            if ((cp in 0x3040..0x309F) || (cp in 0x30A0..0x30FF)) {
                hasKana = true
                continue
            }
            if (cp in 0xAC00..0xD7AF) {
                hasHangul = true
                continue
            }
            if (cp in 0x4E00..0x9FFF) {
                hasCjk = true
                continue
            }
            if (cp in 0x0400..0x04FF) {
                hasCyrillic = true
                continue
            }
            sawLatinLetter = sawLatinLetter ||
                (cp >= 'A'.code && cp <= 'Z'.code) || (cp >= 'a'.code && cp <= 'z'.code) ||
                (cp in 0x00C0..0x024F)
            if (cp == 'ñ'.code || cp == '¿'.code || cp == '¡'.code) return "es"
            if (cp == 'ß'.code) return "de"
            if (cp == 'œ'.code) return "fr"
            if (cp == 'ä'.code || cp == 'ö'.code) de++
            if (cp == 'â'.code || cp == 'ê'.code || cp == 'ë'.code || cp == 'î'.code ||
                cp == 'ï'.code || cp == 'ô'.code || cp == 'û'.code || cp == 'ç'.code
            ) {
                fr++
            }
            if (cp == 'ì'.code || cp == 'ò'.code || cp == 'ù'.code) it++
            if (cp == 'ã'.code || cp == 'õ'.code) pt++
        }
        if (hasKana) return "ja"
        if (hasHangul) return "ko"
        if (hasCjk) return "zh"
        if (hasCyrillic) return "ru"
        if (!sawLatinLetter) return null
        val best = Math.max(Math.max(de, fr), Math.max(it, pt))
        if (best < 1) return null
        var winners = 0
        var winLang: String? = null
        if (de == best) {
            winners++
            winLang = "de"
        }
        if (fr == best) {
            winners++
            winLang = "fr"
        }
        if (it == best) {
            winners++
            winLang = "it"
        }
        if (pt == best) {
            winners++
            winLang = "pt"
        }
        return if (winners == 1) winLang else null
    }

    @JvmStatic
    fun detectLatinByStopwords(text: String?): String? {
        if (text == null || text.isEmpty()) return null
        val parts = text.lowercase(Locale.ROOT).split(Regex("[^a-z\\u00C0-\\u024F]+"))
        val sets = arrayOf(STOP_EN, STOP_ES, STOP_FR, STOP_DE, STOP_IT, STOP_PT)
        val langs = arrayOf("en", "es", "fr", "de", "it", "pt")
        val scores = IntArray(6)
        val ultraSeen = BooleanArray(6)
        for (tok in parts) {
            if (tok.isEmpty()) continue
            for (i in 0 until 6) {
                if (sets[i].contains(tok)) {
                    scores[i]++
                    if (ULTRA_EXCLUSIVE.contains(tok)) ultraSeen[i] = true
                }
            }
        }
        var best = 0
        for (s in scores) if (s > best) best = s
        if (best < 1) return null
        var winners = 0
        var winIdx = -1
        for (i in 0 until 6) {
            if (scores[i] == best) {
                winners++
                winIdx = i
            }
        }
        return if (winners == 1 && (best >= 2 || ultraSeen[winIdx])) langs[winIdx] else null
    }
}
