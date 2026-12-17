package com.marodriguezd.auratranscribe

import java.util.Comparator
import java.util.Locale

/**
 * Pure snippet matcher: replaces trigger phrases in a finished dictation
 * with their saved expansions. Deliberately independent of the LLM
 * post-processing — the overlay calls it on the final text whether or not
 * post-processing ran, and because it runs after post-processing the
 * expansion is inserted verbatim, never rewritten by a model.
 *
 * Matching rules:
 * - Case-insensitive (per-character fold).
 * - Word boundaries on both sides: the characters immediately before and
 *   after the matched span must not be letters or digits, so "email" never
 *   fires inside "emails" or "myemail".
 * - Longest trigger wins where triggers overlap at one position.
 * - A single space in a trigger matches any run of whitespace in the text
 *   (dictation spacing is not exact); the matched span covers the whole run.
 * - Single pass over the original text: inserted expansions are never
 *   re-scanned, so an expansion containing another trigger stays literal
 *   and expansion always terminates.
 */
object SnippetExpander {

    /** A trigger prepared for matching: whitespace-collapsed, case-folded. */
    private class Prepared(val foldedTrigger: String, val expansion: String)

    @JvmStatic
    fun expand(text: String?, snippets: List<SnippetStore.Snippet?>?): String? {
        if (text.isNullOrEmpty() || snippets.isNullOrEmpty()) {
            return text
        }
        val prepared = prepare(snippets)
        if (prepared.isEmpty()) return text
        val out = StringBuilder(text.length)
        var i = 0
        val n = text.length
        while (i < n) {
            var matchEnd = -1
            var expansion: String? = null
            if (i == 0 || !Character.isLetterOrDigit(text[i - 1])) {
                for (candidate in prepared) {
                    val end = matchAt(text, i, candidate.foldedTrigger)
                    if (end > i) {
                        matchEnd = end
                        expansion = candidate.expansion
                        break
                    }
                }
            }
            if (matchEnd > i) {
                out.append(expansion)
                i = matchEnd
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }

    private fun prepare(snippets: List<SnippetStore.Snippet?>): List<Prepared> {
        val prepared = ArrayList<Prepared>()
        for (snippet in snippets) {
            if (snippet == null) continue
            val folded = foldTrigger(snippet.trigger)
            if (folded.isEmpty() || snippet.expansion == null) continue
            prepared.add(Prepared(folded, snippet.expansion))
        }
        // Longest first, so at any position the longest trigger wins.
        prepared.sortWith(
            Comparator.comparingInt<Prepared> { it.foldedTrigger.length }.reversed(),
        )
        return prepared
    }

    /** Trims, collapses whitespace runs to one space, and case-folds. */
    @JvmStatic
    fun foldTrigger(trigger: String?): String {
        if (trigger == null) return ""
        val lowered = trigger.lowercase(Locale.ROOT)
        val sb = StringBuilder(lowered.length)
        var pendingSpace = false
        for (i in lowered.indices) {
            val c = lowered[i]
            if (Character.isWhitespace(c)) {
                pendingSpace = sb.isNotEmpty()
            } else {
                if (pendingSpace) sb.append(' ')
                pendingSpace = false
                sb.append(c)
            }
        }
        return sb.toString()
    }

    /**
     * Tries to match [foldedTrigger] at [start] in [text]; returns the end
     * index (exclusive) of the matched span, or -1. The caller has already
     * checked the boundary before [start]; this checks the boundary after
     * the span.
     */
    private fun matchAt(text: String, start: Int, foldedTrigger: String): Int {
        var p = start
        val n = text.length
        val m = foldedTrigger.length
        for (t in 0 until m) {
            val tc = foldedTrigger[t]
            if (tc == ' ') {
                if (p >= n || !Character.isWhitespace(text[p])) return -1
                while (p < n && Character.isWhitespace(text[p])) p++
            } else {
                if (p >= n || Character.toLowerCase(text[p]) != tc) return -1
                p++
            }
        }
        if (p < n && Character.isLetterOrDigit(text[p])) return -1
        return p
    }
}
