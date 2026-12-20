package com.marodriguezd.auratranscribe

import android.util.Log
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

class CorrectionLearner(private val filesDir: File?) {

    companion object {
        private const val TAG = "CorrectionLearner"
    }

    enum class Outcome {
        IGNORED,
        RECORDED_CANDIDATE,
        PROMOTED
    }

    /**
     * Records one observed correction as pair candidates
     * (`heard => corrected`). The pair — not just the corrected
     * word — is what gets learned: on the [MIN_PROMOTIONS]th
     * sighting the pair line joins the dictionary, where the Rust
     * corrector applies it to the exact mishearing. A correction whose
     * pair is already in the dictionary, or whose corrected word is
     * already a dictionary word on its own (the phonetic corrector
     * already maps the mishearing to it), teaches nothing and is
     * ignored. Legacy word-only candidates recorded by older versions
     * keep loading and promoting as bare words.
     */
    fun recordObservation(originalInserted: String?, observedEdited: String?): Outcome {
        if (filesDir == null) return Outcome.IGNORED
        val pairs = extractCorrectionPairs(originalInserted, observedEdited)
        if (pairs.isEmpty()) return Outcome.IGNORED
        synchronized(IO_LOCK) {
            val existingWords = loadCustomWordsSetLocked()
            val candidates = loadCandidatesLocked()
            var changed = false
            var recorded = false
            var promoted = false
            val seenInThisObservation = LinkedHashSet<String>()
            for (pair in pairs) {
                val candidate = pairCandidateKey(pair[0], pair[1])
                // The same correction twice in one text is one sighting,
                // never two: the two-sighting rule counts observations.
                if (!seenInThisObservation.add(candidate)) continue
                if (existingWords.contains(candidate) || existingWords.contains(pair[1])) {
                    if (candidates.remove(candidate) != null) changed = true
                    continue
                }
                val nextCount = (candidates[candidate] ?: 0) + 1
                if (nextCount < MIN_PROMOTIONS) {
                    candidates.remove(candidate)
                    candidates[candidate] = nextCount
                    recorded = true
                    changed = true
                    continue
                }
                if (!appendCustomWordLocked(candidate)) continue
                existingWords.add(candidate)
                recordLearnedOriginLocked(candidate)
                if (candidates.remove(candidate) != null) changed = true
                promoted = true
            }
            var saved = true
            if (changed) {
                trimCandidatesLocked(candidates)
                saved = saveCandidatesLocked(candidates)
            }
            if (!saved) {
                // The report must not claim what the disk does not
                // hold (B14): a promotion already persisted its word
                // in the dictionary, so PROMOTED stands; a merely
                // recorded candidate persisted nothing.
                Log.w(TAG, "recordObservation: candidates save failed; outcome adjusted")
                if (!promoted) return Outcome.IGNORED
            }
            if (promoted) return Outcome.PROMOTED
            return if (recorded) Outcome.RECORDED_CANDIDATE else Outcome.IGNORED
        }
    }

    fun loadCandidates(): Map<String, Int> {
        if (filesDir == null) return emptyMap()
        synchronized(IO_LOCK) {
            return loadCandidatesLocked()
        }
    }

    /**
     * Promotes a pending candidate into the custom words right away (the
     * Dictionary screen's Accept action), without waiting for the second
     * sighting [recordObservation] requires. Returns false when the
     * word is not a pending candidate or the dictionary write fails.
     */
    fun promoteCandidate(word: String?): Boolean {
        if (filesDir == null || word == null || word.trim { it <= ' ' }.isEmpty()) return false
        val candidate = word.trim { it <= ' ' }
        synchronized(IO_LOCK) {
            val candidates = loadCandidatesLocked()
            if (!candidates.containsKey(candidate)) return false
            val alreadyInDictionary = loadCustomWordsSetLocked().contains(candidate)
            if (!alreadyInDictionary && !appendCustomWordLocked(candidate)) {
                return false
            }
            if (!alreadyInDictionary) recordLearnedOriginLocked(candidate)
            candidates.remove(candidate)
            return saveCandidatesLocked(candidates)
        }
    }

    /**
     * The dictionary entries the learner itself put there, as opposed
     * to the ones the user typed. Origins live in their own sidecar
     * file (one entry per line, the entry's exact dictionary text): the
     * `custom_words` file is the Rust corrector's contract and
     * gains no annotation, so existing dictionaries — and older app
     * versions reading them — are untouched. A missing sidecar simply
     * means every entry counts as added by hand.
     */
    fun loadLearnedOrigins(): Set<String> {
        if (filesDir == null) return emptySet()
        synchronized(IO_LOCK) {
            return loadLearnedOriginsLocked()
        }
    }

    /** Drops the learned origin of entries that left the dictionary. */
    fun forgetLearnedOrigins(entries: Collection<String?>?): Int {
        if (filesDir == null || entries == null || entries.isEmpty()) return 0
        synchronized(IO_LOCK) {
            val origins = loadLearnedOriginsLocked()
            var removed = 0
            for (entry in entries) {
                if (entry != null && origins.remove(entry.trim { it <= ' ' })) removed++
            }
            if (removed > 0) saveLearnedOriginsLocked(origins)
            return removed
        }
    }

    private fun loadLearnedOriginsLocked(): LinkedHashSet<String> {
        return parseCustomWordsSet(
            MarkerFileHelper.readStringFromFile(filesDir, ORIGINS_FILE, "")
        )
    }

    private fun recordLearnedOriginLocked(entry: String) {
        val origins = loadLearnedOriginsLocked()
        if (origins.add(entry)) saveLearnedOriginsLocked(origins)
    }

    private fun saveLearnedOriginsLocked(origins: Set<String>) {
        val sb = StringBuilder()
        for (origin in origins) {
            if (sb.length > 0) sb.append('\n')
            sb.append(origin)
        }
        MarkerFileHelper.writeStringToFile(filesDir, ORIGINS_FILE, sb.toString())
    }

    fun removeCandidate(word: String?): Boolean {
        if (filesDir == null || word == null || word.trim { it <= ' ' }.isEmpty()) return false
        synchronized(IO_LOCK) {
            val candidates = loadCandidatesLocked()
            return candidates.remove(word.trim { it <= ' ' }) != null
                && saveCandidatesLocked(candidates)
        }
    }

    fun removeCandidates(words: Collection<String?>?): Int {
        if (filesDir == null || words == null || words.isEmpty()) return 0
        synchronized(IO_LOCK) {
            val candidates = loadCandidatesLocked()
            var removed = 0
            for (w in words) {
                if (w != null && candidates.remove(w.trim { it <= ' ' }) != null) removed++
            }
            if (removed > 0) saveCandidatesLocked(candidates)
            return removed
        }
    }

    private fun loadCustomWordsSetLocked(): LinkedHashSet<String> {
        return parseCustomWordsSet(
            MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "")
        )
    }

    private fun appendCustomWordLocked(word: String): Boolean {
        val existing = MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "")
        val updated = if (existing == null || existing.isEmpty()) {
            word
        } else {
            existing + "\n" + word
        }
        return MarkerFileHelper.writeStringToFile(filesDir, CUSTOM_WORDS_FILE, updated)
    }

    private fun loadCandidatesLocked(): LinkedHashMap<String, Int> {
        val map = LinkedHashMap<String, Int>()
        val raw = MarkerFileHelper.readStringFromFile(filesDir, CANDIDATES_FILE, null)
        if (raw == null || raw.isEmpty()) return map
        for (line in Pattern.compile("\\r?\\n").split(raw)) {
            val trimmed = line.trim { it <= ' ' }
            val eq = trimmed.lastIndexOf('=')
            if (eq <= 0 || eq >= trimmed.length - 1) continue
            var word = trimmed.substring(0, eq).trim { it <= ' ' }
            if (isValidPairCandidateKey(word)) {
                val pair = parsePair(word)!!
                word = pairCandidateKey(pair[0], pair[1])
            } else if (!isValidCandidateWord(word)) {
                continue
            }
            try {
                val count = trimmed.substring(eq + 1).trim { it <= ' ' }.toInt()
                if (count > 0) {
                    map.remove(word)
                    map[word] = count
                }
            } catch (ignored: NumberFormatException) {
            }
        }
        trimCandidatesLocked(map)
        return map
    }

    private fun saveCandidatesLocked(candidates: Map<String, Int>): Boolean {
        val sb = StringBuilder()
        for (entry in candidates.entries) {
            if (sb.length > 0) sb.append('\n')
            sb.append(entry.key).append('=').append(entry.value)
        }
        return MarkerFileHelper.writeStringToFile(filesDir, CANDIDATES_FILE, sb.toString())
    }

    override fun toString(): String {
        return "CorrectionLearner{minPromotions=" + MIN_PROMOTIONS +
            ", maxCandidates=" + MAX_CANDIDATES + "}"
    }

    class ObservationWindow(
        originalInserted: String?,
        targetPackage: String?,
        startedAtMs: Long,
        windowMs: Long,
        restartOnEdit: Boolean,
        sessionAnchored: Boolean
    ) {
        private val originalInserted: String = originalInserted ?: ""
        private val targetPackage: String = targetPackage ?: ""
        private val startedAtMs: Long = startedAtMs
        private val windowMs: Long = if (windowMs > 0) windowMs else OBSERVATION_WINDOW_MS
        private val restartOnEdit: Boolean = restartOnEdit
        private val sessionAnchored: Boolean = sessionAnchored
        private var latestObserved: String? = null
        private var lastEditAtMs: Long = 0
        private var hasEdit = false
        private var finalized = false

        constructor(originalInserted: String?, targetPackage: String?, startedAtMs: Long) :
            this(originalInserted, targetPackage, startedAtMs, OBSERVATION_WINDOW_MS, false)

        constructor(
            originalInserted: String?,
            targetPackage: String?,
            startedAtMs: Long,
            windowMs: Long,
            restartOnEdit: Boolean
        ) : this(originalInserted, targetPackage, startedAtMs, windowMs, restartOnEdit, false)

        fun getOriginalInserted(): String {
            return originalInserted
        }

        fun getTargetPackage(): String {
            return targetPackage
        }

        private fun deadlineMs(): Long {
            if (sessionAnchored && !hasEdit) return Long.MAX_VALUE
            return (if (restartOnEdit && hasEdit) lastEditAtMs else startedAtMs) + windowMs
        }

        fun onEdit(observedText: String?, nowMs: Long): Boolean {
            if (finalized || observedText == null) return false
            if (nowMs > deadlineMs()) {
                finalized = true
                return false
            }
            latestObserved = observedText
            lastEditAtMs = nowMs
            hasEdit = true
            return true
        }

        fun isExpired(nowMs: Long): Boolean {
            return finalized || nowMs > deadlineMs()
        }

        fun isDebounceElapsed(nowMs: Long): Boolean {
            return !finalized && hasEdit && nowMs - lastEditAtMs >= DEBOUNCE_MS
        }

        fun consumeForEvaluation(): String? {
            val result = if (finalized || !hasEdit) null else latestObserved
            finalized = true
            return result
        }

        fun cancel() {
            finalized = true
            latestObserved = null
            hasEdit = false
        }

        override fun toString(): String {
            return "ObservationWindow{originalLen=" + originalInserted.length +
                ", hasEdit=" + hasEdit + ", finalized=" + finalized + "}"
        }
    }

    companion object {
        const val CUSTOM_WORDS_FILE = MarkerStore.CUSTOM_WORDS
        const val CANDIDATES_FILE = MarkerStore.CUSTOM_WORDS_CANDIDATES
        const val ORIGINS_FILE = MarkerStore.CUSTOM_WORDS_ORIGINS
        const val MIN_PROMOTIONS = 2
        const val MAX_CANDIDATES = 200

        /** Most words a single multi-word fold correction may span. */
        const val MAX_FOLD_CORRECTION_WORDS = 3
        const val MIN_WORD_LENGTH = 3
        const val MAX_WORD_LENGTH = 40
        const val OBSERVATION_WINDOW_MS = 10_000L

        /**
         * The accessibility path's longer window: a correction made after
         * re-reading the inserted text still counts, and every edit slides
         * the deadline. Only the accessibility service asks for it — the
         * IME's own observer keeps the default window.
         */
        const val ACCESSIBILITY_OBSERVATION_WINDOW_MS = 30_000L
        const val DEBOUNCE_MS = 2_500L

        private val IO_LOCK = Any()

        @JvmStatic
        fun extractSingleWordCorrection(
            originalInserted: String?,
            observedEdited: String?
        ): String? {
            val pair = extractCorrectionPair(originalInserted, observedEdited)
            return pair?.get(1)
        }

        /**
         * The full correction behind [extractSingleWordCorrection]:
         * `{heardForm, correctedForm}` when the observed edit changes
         * exactly one word into a plausible correction of it, null otherwise.
         * Learning records the pair (see [recordObservation]), because
         * the wrong form is what a future dictation needs pinned down.
         */
        @JvmStatic
        fun extractCorrectionPair(
            originalInserted: String?,
            observedEdited: String?
        ): Array<String>? {
            if (originalInserted == null || observedEdited == null) return null
            val orig = tokenize(originalInserted)
            val obs = tokenize(observedEdited)
            val m = orig.size
            val n = obs.size
            if (m == 0 || n == 0 || n < m) return null
            var oldWord: String? = null
            var newWord: String? = null
            if (n == m) {
                var diffIdx = -1
                for (i in 0 until m) {
                    if (orig[i] == obs[i]) continue
                    if (diffIdx >= 0) return null
                    diffIdx = i
                }
                if (diffIdx < 0) return null
                oldWord = orig[diffIdx]
                newWord = obs[diffIdx]
            } else {
                if (m < 2) return null
                var matches = 0
                for (offset in 0..(n - m)) {
                    var diffs = 0
                    var diffIdx = -1
                    for (k in 0 until m) {
                        if (orig[k] == obs[offset + k]) continue
                        diffs++
                        diffIdx = k
                        if (diffs > 1) break
                    }
                    if (diffs == 0) return null
                    if (diffs != 1) continue
                    val candidateOld = orig[diffIdx]
                    val candidateNew = obs[offset + diffIdx]
                    val wasFirst = matches == 0
                    matches++
                    if (wasFirst) {
                        oldWord = candidateOld
                        newWord = candidateNew
                    } else if (candidateOld != oldWord || candidateNew != newWord) {
                        return null
                    }
                }
                if (matches == 0) return null
            }
            return if (oldWord != null && newWord != null && isValidCandidateWord(newWord)
                && isPlausibleCorrection(oldWord, newWord)
            ) {
                arrayOf(oldWord, newWord)
            } else {
                null
            }
        }

        /** Canonical candidates-file key (and dictionary line) for a pair. */
        @JvmStatic
        fun pairCandidateKey(wrongForm: String?, rightForm: String?): String {
            return wrongForm + " => " + rightForm
        }

        /**
         * Whether a candidates-file key is a learnable pair: it parses as a
         * `wrong => right` line and both sides are valid candidate
         * words. Pair keys are stored in the same candidates file as plain
         * words (which never contain `=`), so old readers skip pair
         * lines and new readers keep accepting legacy word-only files.
         */
        @JvmStatic
        fun isValidPairCandidateKey(key: String?): Boolean {
            val pair = parsePair(key)
            return pair != null && isValidCandidateWord(pair[0]) && isValidCandidateWord(pair[1])
        }

        @JvmStatic
        fun isValidCandidateWord(word: String?): Boolean {
            if (word == null) return false
            val len = word.length
            if (len < MIN_WORD_LENGTH || len > MAX_WORD_LENGTH
                || word.startsWith("#") || word.indexOf('@') >= 0 || word.indexOf('=') >= 0
            ) {
                return false
            }
            val lower = word.lowercase(Locale.ROOT)
            if (lower.contains("://") || lower.startsWith("www.")) return false
            var hasLetter = false
            for (i in 0 until len) {
                val c = word[i]
                if (c.code < 0x20 || c.code == 0x7F || Character.isWhitespace(c)) return false
                hasLetter = hasLetter || Character.isLetter(c)
            }
            return hasLetter
        }

        @JvmStatic
        fun isPlausibleCorrection(oldWord: String?, newWord: String?): Boolean {
            if (oldWord == null || newWord == null || oldWord == newWord) return false
            val a = foldForComparison(oldWord)
            val b = foldForComparison(newWord)
            if (a.isEmpty() || b.isEmpty()) return false
            if (a == b) return true
            val maxLen = maxOf(a.length, b.length)
            val dist = levenshtein(a, b)
            return dist <= maxOf(3, maxLen / 2) && dist < maxLen
        }

        /**
         * Every learnable correction in one observed edit: the classic
         * single-word correction of [extractCorrectionPair], or —
         * when the edit changes two or three words — a multi-word
         * correction only if *every* changed word is the same word
         * modulo case and accents (a fold correction: "nueva york" →
         * "Nueva York"). That is the strictest plausibility class the
         * single-word path already trusts; a multi-word edit that rewrites
         * any word for a different one stays unlearnable, because at two
         * words the false-positive cost of guessing explodes. Punctuation
         * edits are invisible here by design: the tokenizer strips
         * surrounding punctuation before anything is compared.
         */
        @JvmStatic
        fun extractCorrectionPairs(
            originalInserted: String?,
            observedEdited: String?
        ): List<Array<String>> {
            val single = extractCorrectionPair(originalInserted, observedEdited)
            if (single != null) {
                val one = ArrayList<Array<String>>(1)
                one.add(single)
                return one
            }
            if (originalInserted == null || observedEdited == null) {
                return emptyList()
            }
            val orig = tokenize(originalInserted)
            val obs = tokenize(observedEdited)
            if (orig.isEmpty() || orig.size != obs.size) return emptyList()
            val pairs = ArrayList<Array<String>>()
            for (i in orig.indices) {
                val heard = orig[i]
                val corrected = obs[i]
                if (heard == corrected) continue
                if (foldForComparison(heard) != foldForComparison(corrected)
                    || !isValidCandidateWord(corrected)
                ) {
                    return emptyList()
                }
                pairs.add(arrayOf(heard, corrected))
            }
            if (pairs.size < 2 || pairs.size > MAX_FOLD_CORRECTION_WORDS) {
                return emptyList()
            }
            return pairs
        }

        @JvmStatic
        fun parseCustomWords(raw: String?): Set<String> {
            return parseCustomWordsSet(raw)
        }

        private fun parseCustomWordsSet(raw: String?): LinkedHashSet<String> {
            val words = LinkedHashSet<String>()
            if (raw == null || raw.isEmpty()) return words
            for (line in Pattern.compile("\\r?\\n").split(raw)) {
                val trimmed = line.trim { it <= ' ' }
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) words.add(trimmed)
            }
            return words
        }

        /**
         * Splits a dictionary line into a replacement pair. A line of the form
         * `wrong => right` (the syntax the Rust corrector applies: the
         * wrong form, matched exactly or phonetically, is replaced by the right
         * form verbatim) returns `{wrong, right}`; any other line —
         * including a pair with an empty side or a `#` comment — returns
         * null. A pair line is a single entry everywhere else:
         * [parseCustomWords] keeps it whole and the Dictionary screen edits it
         * as one row.
         */
        @JvmStatic
        fun parsePair(line: String?): Array<String>? {
            if (line == null) return null
            val trimmed = line.trim { it <= ' ' }
            if (trimmed.startsWith("#")) return null
            val arrow = trimmed.indexOf("=>")
            if (arrow < 0) return null
            val wrong = trimmed.substring(0, arrow).trim { it <= ' ' }
            val right = trimmed.substring(arrow + 2).trim { it <= ' ' }
            if (wrong.isEmpty() || right.isEmpty()) return null
            return arrayOf(wrong, right)
        }

        @JvmStatic
        fun isPairLine(line: String?): Boolean {
            return parsePair(line) != null
        }

        private fun trimCandidatesLocked(candidates: MutableMap<String, Int>) {
            val it = candidates.entries.iterator()
            while (candidates.size > MAX_CANDIDATES && it.hasNext()) {
                it.next()
                it.remove()
            }
        }

        @JvmStatic
        fun tokenize(text: String?): List<String> {
            if (text == null || text.isEmpty()) return emptyList()
            val parts = Pattern.compile("\\s+").split(text.trim { it <= ' ' })
            val tokens = ArrayList<String>(parts.size)
            for (part in parts) {
                val cleaned = stripSurroundingPunctuation(part)
                if (cleaned.isNotEmpty()) tokens.add(cleaned)
            }
            return tokens
        }

        private fun stripSurroundingPunctuation(token: String?): String {
            if (token == null || token.isEmpty()) return ""
            var start = 0
            var end = token.length
            while (start < end && !Character.isLetterOrDigit(token[start])) start++
            while (end > start && !Character.isLetterOrDigit(token[end - 1])
                && token[end - 1] != '+'
            ) {
                end--
            }
            return token.substring(start, end)
        }

        private fun foldForComparison(value: String): String {
            return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
        }

        @JvmStatic
        fun levenshtein(a: String, b: String): Int {
            val m = a.length
            val n = b.length
            var prev = IntArray(n + 1)
            var curr = IntArray(n + 1)
            for (j in 0..n) prev[j] = j
            for (i in 1..m) {
                curr[0] = i
                val ca = a[i - 1]
                for (j in 1..n) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    curr[j] = minOf(minOf(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[n]
        }
    }
}
