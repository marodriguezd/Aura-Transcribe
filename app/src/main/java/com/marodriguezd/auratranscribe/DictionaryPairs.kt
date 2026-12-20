package com.marodriguezd.auratranscribe

import java.io.File

/**
 * The replacement pairs of the `custom_words` file (`wrong => right`
 * lines), written from outside the Dictionary destination — today
 * from the history card's fix sheet (piece M7c): the user hears what
 * the recogniser made of a term in the entry's original view and
 * dictates what it should have said, and the pair lands here so the
 * proximity stage (§8.3) applies it from the next dictation on.
 *
 * The write discipline mirrors [CorrectionLearner]'s appends: the
 * whole file is read, the pair set is edited in memory and the file
 * is rewritten through [MarkerFileHelper], under a lock, so a pair
 * write can never interleave with another one. Everything that is
 * not a pair line for the same heard side — terms, other pairs,
 * comments, blank lines — is preserved verbatim and in order.
 */
object DictionaryPairs {
    private val IO_LOCK = Any()

    /**
     * Inserts the pair `heard => right`, replacing any existing pair
     * whose heard side matches (trimmed, case-insensitive: the
     * corrector normalises keys the same way). Returns false when
     * either side is blank or the write fails.
     */
    @JvmStatic
    fun upsertPair(filesDir: File?, heard: String?, right: String?): Boolean {
        if (filesDir == null) return false
        val wrong = heard?.trim { it <= ' ' } ?: return false
        val replacement = right?.trim { it <= ' ' } ?: return false
        if (wrong.isEmpty() || replacement.isEmpty()) return false
        synchronized(IO_LOCK) {
            val raw = MarkerFileHelper.readStringFromFile(
                filesDir, MarkerStore.CUSTOM_WORDS, ""
            ) ?: ""
            val kept = ArrayList<String>()
            for (line in raw.split('\n')) {
                if (isPairFor(line, wrong)) continue
                kept.add(line)
            }
            while (kept.isNotEmpty() && kept[kept.size - 1].isEmpty()) {
                kept.removeAt(kept.size - 1)
            }
            kept.add("$wrong => $replacement")
            return MarkerFileHelper.writeStringToFile(
                filesDir, MarkerStore.CUSTOM_WORDS, kept.joinToString("\n")
            )
        }
    }

    /** True when `line` is a pair line whose heard side is `wrong`. */
    private fun isPairFor(line: String, wrong: String): Boolean {
        val separator = line.indexOf("=>")
        if (separator < 0) return false
        return line.substring(0, separator).trim { it <= ' ' }
            .equals(wrong, ignoreCase = true)
    }
}
