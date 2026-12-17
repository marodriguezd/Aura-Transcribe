package com.marodriguezd.auratranscribe

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.Objects
import java.util.regex.Pattern

/**
 * Voice-triggered snippets (Wispr Flow parity, adapted): the user saves a
 * trigger phrase and the text it expands to; when the finished dictation
 * contains the phrase, [SnippetExpander] swaps that span for the
 * saved text. Fully on-device and independent of post-processing.
 *
 * Storage follows the [DictationHistory] pattern: one marker
 * file ([MarkerStore.SNIPPETS]) in `filesDir()`, written
 * atomically through [MarkerFileHelper], one line per snippet,
 * `<base64(trigger)>\t<base64(expansion)>` in UTF-8. Base64 keeps
 * multi-line expansions and any punctuation from breaking the line
 * format, and malformed lines are skipped on load instead of failing
 * the whole list. The list is capped at [MAX_SNIPPETS] entries so
 * the whole-file rewrite on every edit stays trivial.
 */
object SnippetStore {
    const val FILE_NAME = MarkerStore.SNIPPETS
    const val MAX_TRIGGER_CHARS = 60
    const val MAX_EXPANSION_CHARS = 4000
    const val MAX_SNIPPETS = 200

    /** One saved snippet: a trigger phrase and its expansion text. */
    class Snippet(
        @JvmField val trigger: String,
        @JvmField val expansion: String
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Snippet) return false
            return Objects.equals(trigger, other.trigger)
                && Objects.equals(expansion, other.expansion)
        }

        override fun hashCode(): Int {
            return Objects.hash(trigger, expansion)
        }

        override fun toString(): String {
            return "Snippet{trigger=" + trigger + ", expansionChars=" +
                expansion.length + "}"
        }
    }

    /** Why a candidate snippet cannot be saved; [NONE] when it can. */
    enum class Problem {
        NONE,
        EMPTY_TRIGGER,
        TRIGGER_TOO_LONG,
        EMPTY_EXPANSION,
        EXPANSION_TOO_LONG
    }

    /**
     * Validates a trigger/expansion pair as the editor collects it. The
     * trigger is judged trimmed (that is how it is stored and matched);
     * the expansion is judged as typed, so deliberate leading or trailing
     * spacing survives, but an all-whitespace expansion is empty.
     */
    @JvmStatic
    fun validate(trigger: String?, expansion: String?): Problem {
        val trimmedTrigger = if (trigger != null) trigger.trim { it <= ' ' } else ""
        if (trimmedTrigger.isEmpty()) return Problem.EMPTY_TRIGGER
        if (trimmedTrigger.length > MAX_TRIGGER_CHARS) return Problem.TRIGGER_TOO_LONG
        if (expansion == null || expansion.trim { it <= ' ' }.isEmpty()) {
            return Problem.EMPTY_EXPANSION
        }
        if (expansion.length > MAX_EXPANSION_CHARS) return Problem.EXPANSION_TOO_LONG
        return Problem.NONE
    }

    /** The stored form of a trigger: trimmed, as the user typed it. */
    @JvmStatic
    fun normalizeTrigger(trigger: String?): String {
        return if (trigger != null) trigger.trim { it <= ' ' } else ""
    }

    /** Identity used for duplicates and matching: trimmed, case-folded. */
    @JvmStatic
    fun triggerKey(trigger: String?): String {
        return normalizeTrigger(trigger).lowercase(Locale.ROOT)
    }

    @JvmStatic
    fun parse(raw: String?): List<Snippet> {
        val out = ArrayList<Snippet>()
        if (raw == null || raw.isEmpty()) return out
        val byKey = LinkedHashMap<String, Snippet>()
        for (line in Pattern.compile("\\r?\\n").split(raw)) {
            if (line.isEmpty()) continue
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab >= line.length - 1) continue
            val trigger: String
            val expansion: String
            try {
                trigger = String(
                    Base64.getDecoder().decode(line.substring(0, tab)),
                    StandardCharsets.UTF_8
                )
                expansion = String(
                    Base64.getDecoder().decode(line.substring(tab + 1)),
                    StandardCharsets.UTF_8
                )
            } catch (malformed: IllegalArgumentException) {
                continue
            }
            if (validate(trigger, expansion) != Problem.NONE) continue
            val key = triggerKey(trigger)
            if (!byKey.containsKey(key)) {
                byKey[key] = Snippet(normalizeTrigger(trigger), expansion)
            }
            if (byKey.size >= MAX_SNIPPETS) break
        }
        out.addAll(byKey.values)
        return out
    }

    @JvmStatic
    fun serialize(snippets: List<Snippet?>?): String {
        if (snippets == null || snippets.isEmpty()) return ""
        val sb = StringBuilder()
        val encoder = Base64.getEncoder()
        var written = 0
        for (snippet in snippets) {
            if (snippet == null || validate(snippet.trigger, snippet.expansion) != Problem.NONE) {
                continue
            }
            if (written > 0) sb.append('\n')
            sb.append(
                encoder.encodeToString(
                    normalizeTrigger(snippet.trigger).toByteArray(StandardCharsets.UTF_8)
                )
            )
            sb.append('\t')
            sb.append(
                encoder.encodeToString(
                    snippet.expansion.toByteArray(StandardCharsets.UTF_8)
                )
            )
            written++
            if (written >= MAX_SNIPPETS) break
        }
        return sb.toString()
    }

    @JvmStatic
    fun load(filesDir: File?): List<Snippet> {
        if (filesDir == null) return emptyList()
        return parse(MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, ""))
    }

    /**
     * Whole-file save; an empty list removes the file (the helper deletes on
     * empty content, and [load] treats a missing file as empty). The
     * read-back therefore defaults to "" — with a null default an empty save
     * could never verify, because the deleted file reads back as null.
     */
    @JvmStatic
    fun save(filesDir: File?, snippets: List<Snippet?>?): Boolean {
        if (filesDir == null) return false
        val content = serialize(snippets)
        if (!MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, content)) return false
        return content == MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, "")
    }
}
