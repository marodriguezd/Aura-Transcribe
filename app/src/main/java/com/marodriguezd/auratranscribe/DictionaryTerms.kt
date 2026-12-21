package com.marodriguezd.auratranscribe

import android.util.Log
import java.io.File
import java.util.regex.Pattern

/**
 * The dictionary's second source: the terms list (`dictionary_terms`),
 * one term per line, each carrying its correct spelling — a name, a
 * brand, a piece of jargon — with no wrong side. The Rust corrector
 * merges this file over the replacement pairs in `custom_words` and
 * matches the final text against the terms with the same phonetic rules
 * as the pairs, so the first mishearing of a known term is caught
 * before any correction pair exists for it. Pairs stay sovereign: where
 * a pair and a term could both claim a span of text, the pair wins (the
 * matcher's order, not this file's).
 *
 * The list is edited by hand on the Dictionary screen (Handy's
 * manual route): with the full pipeline running, the raw ASR error is
 * not always visible, so a list the user curates from the words they
 * know fail is the reliable half of the hybrid.
 *
 * Storage follows the dictionary's existing conventions: a marker
 * file in `filesDir()` written through [MarkerFileHelper]
 * (an empty value deletes the file), one entry per line, `#`
 * lines are comments. A line is never a pair here — a `wrong =>
 * right` line belongs in `custom_words` and is skipped by the
 * parser, exactly as the Rust side skips it.
 */
class DictionaryTerms(private val filesDir: File?) {

    /** The stored terms, in file order. */
    fun loadTerms(): Set<String> {
        if (filesDir == null) return LinkedHashSet()
        synchronized(IO_LOCK) {
            return parseTerms(
                MarkerFileHelper.readStringFromFile(filesDir, TERMS_FILE, "")
            )
        }
    }

    /** Replaces the stored terms; an empty set deletes the file. */
    fun saveTerms(terms: Set<String>?): Boolean {
        if (filesDir == null) return false
        synchronized(IO_LOCK) {
            return MarkerFileHelper.writeStringToFile(
                filesDir, TERMS_FILE, joinTerms(terms)
            )
        }
    }

    /**
     * One-time move of the plain lines out of `custom_words`
     * into the terms list, run when the Dictionary screen loads:
     * before the hybrid, terms lived as plain lines among the pairs,
     * and each entry should have exactly one home and one editor.
     * Pair lines and comments stay where they are, learned pair
     * origins (keyed by the pair lines' exact text) are untouched, and
     * a plain line the learner later appends as a bare word moves on
     * the next run like any other. Returns the full terms set after
     * the move; when there is nothing to move, no file is written.
     */
    fun migratePlainTerms(): Set<String> {
        if (filesDir == null) return LinkedHashSet()
        synchronized(IO_LOCK) {
            val terms = parseTermsSet(
                MarkerFileHelper.readStringFromFile(filesDir, TERMS_FILE, "")
            )
            val customWords =
                MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "")
            val split = splitPlainLines(customWords)
            val moving = parseTerms(split[1])
            if (moving.isEmpty()) return terms
            terms.addAll(moving)
            if (!MarkerFileHelper.writeStringToFile(filesDir, TERMS_FILE, joinTerms(terms))) {
                // Nothing persisted: the answer is the terms the
                // disk actually holds, not the merged set (B25).
                return parseTermsSet(
                    MarkerFileHelper.readStringFromFile(filesDir, TERMS_FILE, "")
                )
            }
            if (!MarkerFileHelper.writeStringToFile(filesDir, CUSTOM_WORDS_FILE, split[0])) {
                // The terms are persisted; the plain lines remain
                // in the words file too, and the next migration
                // re-run converges (the terms side is a set, so
                // the duplication heals instead of compounding).
                Log.w(TAG, "migratePlainTerms: words rewrite failed; will re-run next time")
            }
            return terms
        }
    }

    companion object {
        private const val TAG = "DictionaryTerms"
        const val TERMS_FILE = MarkerStore.DICTIONARY_TERMS
        const val CUSTOM_WORDS_FILE = MarkerStore.CUSTOM_WORDS

        private val IO_LOCK = Any()

        /**
         * The terms in a terms file's raw content: trimmed non-blank lines
         * in file order, comments and pair lines skipped, duplicates
         * dropped. Mirrors [CorrectionLearner.parseCustomWords] for
         * the pairs file so both sources read the same way.
         */
        @JvmStatic
        fun parseTerms(raw: String?): Set<String> {
            return parseTermsSet(raw)
        }

        private fun parseTermsSet(raw: String?): LinkedHashSet<String> {
            val terms = LinkedHashSet<String>()
            if (raw == null || raw.isEmpty()) return terms
            for (line in Pattern.compile("\\r?\\n").split(raw)) {
                val trimmed = line.trim { it <= ' ' }
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                if (trimmed.contains("=>")) continue
                terms.add(trimmed)
            }
            return terms
        }

        /** The terms file's content for a set of terms, one per line. */
        @JvmStatic
        fun joinTerms(terms: Set<String>?): String {
            val sb = StringBuilder()
            if (terms != null) {
                for (term in terms) {
                    if (sb.length > 0) sb.append('\n')
                    sb.append(term)
                }
            }
            return sb.toString()
        }

        /**
         * Splits `custom_words` content into what stays and what
         * moves: returns `{pairsContent, termsContent}` where the
         * pairs content keeps the pair lines and the comments (the pairs
         * file's own annotations) and the terms content takes the plain
         * lines. Blank lines are dropped from both.
         */
        @JvmStatic
        fun splitPlainLines(customWordsRaw: String?): Array<String> {
            val pairs = StringBuilder()
            val terms = StringBuilder()
            if (customWordsRaw != null) {
                for (line in Pattern.compile("\\r?\\n").split(customWordsRaw)) {
                    val trimmed = line.trim { it <= ' ' }
                    if (trimmed.isEmpty()) continue
                    val target =
                        if (trimmed.startsWith("#") || CorrectionLearner.isPairLine(trimmed)) {
                            pairs
                        } else {
                            terms
                        }
                    if (target.length > 0) target.append('\n')
                    target.append(trimmed)
                }
            }
            return arrayOf(pairs.toString(), terms.toString())
        }
    }
}
