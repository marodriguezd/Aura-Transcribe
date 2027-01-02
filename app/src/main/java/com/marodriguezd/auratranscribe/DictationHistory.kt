package com.marodriguezd.auratranscribe

import android.content.Context
import com.marodriguezd.auratranscribe.trojan.TrojanRecorder
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.regex.Pattern

/**
 * Lightweight on-device history of finished dictations, feeding the Wispr-style
 * home (stats card + full, searchable history list). No new database, no
 * SharedPreferences, no new permissions: one marker-style file in
 * `filesDir()`, written atomically through [MarkerFileHelper],
 * exactly like the other plain markers.
 *
 * Format: one line per entry, newest first,
 * `<epochMillis>\t<base64(UTF-8 text)>[\t<surface>[\t<durationMs>[\t<base64(raw text)>[\t<base64(original text)>[\t<base64(substitutions)>]]]]]`.
 * The substitutions field holds the engine-encoded proximity pairs
 * (piece M7c, see [AsrEngineBridge.lastSubstitutions]) the dictation
 * claimed, so the original view can underline them.
 * Base64 keeps tabs and newlines inside a dictation from breaking the line
 * format, and malformed lines are skipped on load instead of failing the
 * whole history. The trailing fields are optional: files written before
 * they existed load with a `null` surface,
 * [UNKNOWN_DURATION_MS] and `null` raw and original texts, and the writer
 * only appends them when a surface, a duration, a raw text or an original
 * text is known, so
 * old and new lines mix freely in one file. The raw text is the transcript
 * as the surface received it from the ASR engine — the engine's cleanup
 * and proximity correction have already run on it — before refinement
 * and snippet expansion; it is stored only when it differs
 * from the delivered text (see [normalizeRawText]), so the history
 * screen can show what the pipeline changed. The original text (piece
 * M7) is one step further back: the ASR output before ANY correction
 * stage ran, pulled from the engine at record time
 * ([AsrEngineBridge.lastOriginal]); it is stored only when it differs
 * from the raw text (or from the delivered text when no raw text is
 * stored), so the history can show what the correction itself changed
 * and a wrong term can be fixed in the dictionary from what was
 * actually heard. The file is capped at
 * [MAX_ENTRIES] entries and each text at [MAX_TEXT_CHARS]
 * characters; the whole load → prepend → write cycle stays cheap because
 * recording runs on a background executor.
 *
 * Every surface that delivers a finished dictation records into it: the
 * floating overlay ([SURFACE_BUBBLE]), the voice popup
 * ([SURFACE_POPUP]), the system recognition service
 * ([SURFACE_SERVICE]) and file transcription ([SURFACE_FILE]).
 * The live-subtitle service records one entry per finished session
 * ([SURFACE_SUBTITLES]), whose complete form lives in its sidecar —
 * see [SubtitleSessionStore].
 * The IME is the one exception: its delivery path lives entirely inside the
 * frozen `RustInputMethodService` (and the Rust bridges), so it cannot
 * be fed without touching a frozen file — see progress.md §2.AK. Recording
 * runs on a shared single-thread executor so delivery callbacks stay O(1)
 * and never do disk I/O on the UI thread, and the whole cycle is serialized
 * under [RECORD_LOCK]: two dictations delivered back to back can no
 * longer read the same file state and silently overwrite each other's entry.
 */
object DictationHistory {
    const val FILE_NAME = MarkerStore.DICTATION_HISTORY
    const val MAX_ENTRIES = 500
    const val MAX_TEXT_CHARS = 2000

    /** Surface tags stored in the optional third field of an entry line. */
    const val SURFACE_BUBBLE = "bubble"
    const val SURFACE_IME = "ime"
    const val SURFACE_POPUP = "popup"
    const val SURFACE_FILE = "file"
    const val SURFACE_SERVICE = "service"

    /**
     * A finished live-subtitle session, recorded at its close by the
     * subtitle service (piece 4, S6). The entry is only the session's
     * face in the list: the complete session — full text and timed
     * cues — lives in its [SubtitleSessionStore] sidecar, named by
     * this entry's timestamp.
     */
    const val SURFACE_SUBTITLES = "subtitles"

    /** Duration value for entries whose surface did not measure one. */
    const val UNKNOWN_DURATION_MS = -1L

    /** State tag of an entry whose transcription failed (piece M7c). */
    const val STATE_FAILED = "failed"

    /** Serializes the load → prepend → write cycle of [record]. */
    private val RECORD_LOCK = Any()

    /** One reusable writer thread for every recorded dictation. */
    private val RECORD_EXECUTOR: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            val thread = Thread(runnable, "dictation-history")
            thread.isDaemon = true
            thread
        }

    /** One finished dictation. */
    class Entry @JvmOverloads constructor(
        @JvmField val timestampMillis: Long,
        @JvmField val text: String,
        @JvmField val surface: String?,
        @JvmField val durationMs: Long,
        @JvmField val rawText: String?,
        @JvmField val originalText: String? = null,
        @JvmField val substitutions: String? = null,
        @JvmField val state: String? = null
    ) {
        constructor(timestampMillis: Long, text: String) :
            this(timestampMillis, text, null, UNKNOWN_DURATION_MS, null)

        constructor(timestampMillis: Long, text: String, surface: String?, durationMs: Long) :
            this(timestampMillis, text, surface, durationMs, null)

        fun wordCount(): Int {
            return countWords(text)
        }

        /** True when a distinct raw transcript is stored for comparison. */
        fun hasRawText(): Boolean {
            return rawText != null && rawText != text
        }

        /** True when the pre-correction original is stored (piece M7). */
        fun hasOriginalText(): Boolean {
            return originalText != null && originalText != (rawText ?: text)
        }

        /** True when the dictation claimed proximity substitutions (M7c). */
        fun hasSubstitutions(): Boolean {
            return substitutions != null
        }

        /** True when this entry records a failed transcription (M7c). */
        fun hasFailed(): Boolean {
            return state == STATE_FAILED
        }

        /** Same stored entry: same timestamp and same text. */
        fun sameEntry(other: Entry?): Boolean {
            return other != null
                && timestampMillis == other.timestampMillis
                && text == other.text
        }
    }

    /**
     * Records one finished dictation off the calling thread. Blank or null
     * text is ignored, so empty results never pollute the history.
     */
    @JvmStatic
    fun record(context: Context?, text: String?) {
        record(context, text, null, UNKNOWN_DURATION_MS)
    }

    /** Records with the producing surface and, when known, its duration. */
    @JvmStatic
    fun record(context: Context?, text: String?, surface: String?, durationMs: Long) {
        record(context, text, surface, durationMs, null)
    }

    /**
     * Records with the surface, its duration and the raw ASR transcript the
     * surface started from, so the history can show what the pipeline
     * changed. A raw text that matches the delivered text is not stored
     * (see [normalizeRawText]).
     */
    @JvmStatic
    fun record(
        context: Context?,
        text: String?,
        surface: String?,
        durationMs: Long,
        rawText: String?
    ) {
        if (context == null || text == null || text.trim { it <= ' ' }.isEmpty()) return
        val appContext = context.applicationContext
        val copy = text
        // The pre-correction original is pulled HERE, on the delivery
        // callback: the engine keeps only the latest one (piece M7a),
        // so waiting for the executor could read a later dictation's
        // original. The recording itself still runs on the executor.
        // The claimed substitutions travel with it (piece M7c).
        val original = AsrEngineBridge.lastOriginal()
        val substitutions = AsrEngineBridge.lastSubstitutions()
        // The trojan recorder's dictation package (the «Caballo de
        // Troya» seam, src/trojan): the same tuple this entry keeps —
        // delivered text, the deterministic raw, the pre-correction
        // original — written to the recorder's registry for the
        // dictation surfaces. The file and subtitle surfaces record
        // richer packages through their own session hooks and are
        // skipped here. Inert outside the trojan build.
        if (surface == SURFACE_BUBBLE || surface == SURFACE_POPUP ||
                surface == SURFACE_SERVICE) {
            TrojanRecorder.recordDictation(
                    appContext, surface, durationMs, original, rawText, copy)
        }
        RECORD_EXECUTOR.execute {
            record(
                appContext.filesDir, copy, System.currentTimeMillis(),
                surface, durationMs, rawText, original, substitutions
            )
        }
    }

    /**
     * Synchronous variant used by [record] and by
     * tests: prepends the dictation, caps the list and rewrites the file.
     * Returns the stored entries, newest first. The full cycle runs under
     * [RECORD_LOCK] so concurrent callers cannot lose each other's
     * entries.
     */
    @JvmStatic
    fun record(filesDir: File?, text: String?, nowMillis: Long): List<Entry> {
        return record(filesDir, text, nowMillis, null, UNKNOWN_DURATION_MS)
    }

    /** Synchronous variant that also stores the surface and duration. */
    @JvmStatic
    fun record(
        filesDir: File?,
        text: String?,
        nowMillis: Long,
        surface: String?,
        durationMs: Long
    ): List<Entry> {
        return record(filesDir, text, nowMillis, surface, durationMs, null)
    }

    /** Synchronous variant that also stores the raw ASR transcript. */
    @JvmStatic
    fun record(
        filesDir: File?,
        text: String?,
        nowMillis: Long,
        surface: String?,
        durationMs: Long,
        rawText: String?
    ): List<Entry> {
        return record(filesDir, text, nowMillis, surface, durationMs, rawText, null)
    }

    /**
     * Synchronous variant that also stores the pre-correction original
     * (piece M7): the ASR output before the engine's cleanup and
     * proximity stages ran, as pulled from the engine at record time.
     */
    @JvmStatic
    fun record(
        filesDir: File?,
        text: String?,
        nowMillis: Long,
        surface: String?,
        durationMs: Long,
        rawText: String?,
        originalText: String?
    ): List<Entry> {
        return record(
            filesDir, text, nowMillis, surface, durationMs, rawText, originalText, null
        )
    }

    /**
     * Synchronous variant that also stores the encoded proximity
     * substitutions the dictation claimed (piece M7c).
     */
    @JvmStatic
    fun record(
        filesDir: File?,
        text: String?,
        nowMillis: Long,
        surface: String?,
        durationMs: Long,
        rawText: String?,
        originalText: String?,
        substitutions: String?
    ): List<Entry> {
        synchronized(RECORD_LOCK) {
            val entries = load(filesDir)
            if (text == null || text.trim { it <= ' ' }.isEmpty()) return entries
            var trimmed = text.trim { it <= ' ' }
            if (trimmed.length > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS)
            }
            val storedRaw = normalizeRawText(rawText, trimmed)
            entries.add(
                0, Entry(
                    nowMillis, trimmed, surface, durationMs,
                    storedRaw,
                    normalizeOriginalText(originalText, storedRaw ?: trimmed),
                    normalizeSubstitutions(substitutions)
                )
            )
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.size - 1)
            }
            // The returned list is the persisted one: on a failed
            // write, re-read rather than affirm an entry the disk
            // does not hold (B15).
            return if (write(filesDir, entries)) entries else load(filesDir)
        }
    }

    /**
     * Records a transcription that failed (piece M7c): an entry with
     * no text and the [STATE_FAILED] tag, so the history can show the
     * attempt instead of silently dropping it. Off the calling
     * thread, like [record].
     */
    @JvmStatic
    fun recordFailed(context: Context?, surface: String?) {
        if (context == null) return
        val appContext = context.applicationContext
        RECORD_EXECUTOR.execute {
            recordFailed(appContext.filesDir, System.currentTimeMillis(), surface)
        }
    }

    /** The synchronous half of [recordFailed], for tests and the executor. */
    @JvmStatic
    fun recordFailed(filesDir: File?, nowMillis: Long, surface: String?): List<Entry> {
        synchronized(RECORD_LOCK) {
            val entries = load(filesDir)
            entries.add(
                0, Entry(
                    nowMillis, "", surface, UNKNOWN_DURATION_MS,
                    null, null, null, STATE_FAILED
                )
            )
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.size - 1)
            }
            return if (write(filesDir, entries)) entries else load(filesDir)
        }
    }

    /**
     * The stored form of a raw transcript: trimmed, capped at
     * [MAX_TEXT_CHARS], and null when there is nothing to compare —
     * a null or blank raw text, or one that matches the delivered text, so
     * unchanged dictations carry no redundant copy.
     */
    @JvmStatic
    fun normalizeRawText(rawText: String?, deliveredText: String?): String? {
        return normalizeOptionalCopy(rawText, deliveredText)
    }

    /**
     * The stored form of the pre-correction original (piece M7): the
     * same discipline as [normalizeRawText], against the text the
     * correction stages produced — the stored raw text when there is
     * one, the delivered text otherwise. An original that matches it
     * means the correction changed nothing, so no copy is kept.
     */
    @JvmStatic
    fun normalizeOriginalText(originalText: String?, correctedText: String?): String? {
        return normalizeOptionalCopy(originalText, correctedText)
    }

    /**
     * The shared shape of the two optional copies above (review R2):
     * the copy is stored only when it exists and differs from the
     * text it is compared against — trimmed, and capped at
     * [MAX_TEXT_CHARS].
     */
    private fun normalizeOptionalCopy(value: String?, reference: String?): String? {
        if (value == null || reference == null) return null
        val trimmed = value.trim { it <= ' ' }
        if (trimmed.isEmpty() || trimmed == reference) return null
        if (trimmed.length > MAX_TEXT_CHARS) {
            return trimmed.substring(0, MAX_TEXT_CHARS)
        }
        return trimmed
    }

    /**
     * Decodes the stored substitutions encoding (piece M7c) back
     * into (heard, written) pairs, in claim order: pairs joined by
     * U+0002, each pair `heard` U+0001 `written` — the encoding
     * [AsrEngineBridge.lastSubstitutions] documents. Malformed
     * chunks are skipped; a null or blank encoding decodes to none.
     */
    @JvmStatic
    fun decodeSubstitutions(encoded: String?): List<Pair<String, String>> {
        if (encoded.isNullOrBlank()) return emptyList()
        val result = ArrayList<Pair<String, String>>()
        for (chunk in encoded.split('\u0002')) {
            val separator = chunk.indexOf('\u0001')
            if (separator <= 0 || separator >= chunk.length - 1) continue
            result.add(chunk.substring(0, separator) to chunk.substring(separator + 1))
        }
        return result
    }

    /**
     * The stored form of the encoded substitutions (piece M7c): the
     * engine's encoding verbatim — trimmed, capped, and null when the
     * dictation claimed none (the engine already answers null then;
     * this guards direct callers and blank encodings).
     */
    @JvmStatic
    fun normalizeSubstitutions(substitutions: String?): String? {
        if (substitutions == null) return null
        val trimmed = substitutions.trim { it <= ' ' }
        if (trimmed.isEmpty()) return null
        if (trimmed.length > MAX_TEXT_CHARS) {
            return trimmed.substring(0, MAX_TEXT_CHARS)
        }
        return trimmed
    }

    /**
     * Removes the one stored entry matching `entry` (timestamp + text)
     * and rewrites the file. Returns true when an entry was removed. Runs
     * under [RECORD_LOCK] so it cannot race a concurrent record.
     */
    @JvmStatic
    fun deleteEntry(filesDir: File?, entry: Entry?): Boolean {
        if (filesDir == null || entry == null) return false
        synchronized(RECORD_LOCK) {
            val entries = load(filesDir)
            for (i in entries.indices) {
                if (entries[i].sameEntry(entry)) {
                    entries.removeAt(i)
                    // Removed means removed from disk: the rewrite's
                    // outcome is the answer (B15).
                    return write(filesDir, entries)
                }
            }
            return false
        }
    }

    /** Loads the stored entries, newest first. Never null, never throws. */
    @JvmStatic
    fun load(filesDir: File?): MutableList<Entry> {
        val entries = ArrayList<Entry>()
        if (filesDir == null) return entries
        val raw = MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, null)
        if (raw == null || raw.isEmpty()) return entries
        for (line in Pattern.compile("\n").split(raw)) {
            val entry = parseLine(line)
            if (entry != null) entries.add(entry)
        }
        entries.sortWith { a, b -> java.lang.Long.compare(b.timestampMillis, a.timestampMillis) }
        return entries
    }

    /**
     * Entries whose text contains `query`, case-insensitive. A null or
     * blank query returns every entry, so the home list can pass the raw
     * search-box content. Order is preserved.
     */
    @JvmStatic
    fun search(entries: List<Entry>?, query: String?): List<Entry> {
        val result = ArrayList<Entry>()
        if (entries == null) return result
        if (query == null || query.trim { it <= ' ' }.isEmpty()) {
            result.addAll(entries)
            return result
        }
        val needle = query.trim { it <= ' ' }.lowercase(Locale.ROOT)
        for (entry in entries) {
            if (entry.text.lowercase(Locale.ROOT).contains(needle)) result.add(entry)
        }
        return result
    }

    /** Words across all entries, for the home stats card. */
    @JvmStatic
    fun totalWords(entries: List<Entry>?): Long {
        var total: Long = 0
        if (entries == null) return total
        for (entry in entries) {
            total += entry.wordCount()
        }
        return total
    }

    /** Entries dictated on the same local calendar day as `nowMillis`. */
    @JvmStatic
    fun today(entries: List<Entry>?, nowMillis: Long): List<Entry> {
        val result = ArrayList<Entry>()
        if (entries == null) return result
        for (entry in entries) {
            if (isSameDay(entry.timestampMillis, nowMillis)) result.add(entry)
        }
        return result
    }

    /** Word count of one text: whitespace-separated tokens. */
    @JvmStatic
    fun countWords(text: String?): Int {
        if (text == null) return 0
        val trimmed = text.trim { it <= ' ' }
        if (trimmed.isEmpty()) return 0
        return Pattern.compile("\\s+").split(trimmed).size
    }

    @JvmStatic
    fun isSameDay(firstMillis: Long, secondMillis: Long): Boolean {
        val first = Calendar.getInstance()
        first.timeInMillis = firstMillis
        val second = Calendar.getInstance()
        second.timeInMillis = secondMillis
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
            && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
    }

    private fun parseLine(line: String?): Entry? {
        if (line == null) return null
        val fields = Pattern.compile("\t").split(line, -1)
        if (fields.size < 2) return null
        val timestamp: Long
        try {
            timestamp = fields[0].toLong()
        } catch (e: NumberFormatException) {
            return null
        }
        // The state field (eighth, plain like the surface) is read
        // first: it alone licenses an empty text (piece M7c).
        var state: String? = null
        if (fields.size >= 8 && fields[7].isNotEmpty()) state = fields[7]
        val failed = state == STATE_FAILED
        val encoded = fields[1]
        val text: String
        if (encoded.isEmpty()) {
            if (!failed) return null
            text = ""
        } else {
            try {
                val bytes = Base64.getDecoder().decode(encoded)
                text = String(bytes, StandardCharsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                return null
            }
            if (!failed && text.trim { it <= ' ' }.isEmpty()) return null
        }
        var surface: String? = null
        var durationMs = UNKNOWN_DURATION_MS
        var rawText: String? = null
        if (fields.size >= 3 && fields[2].isNotEmpty()) surface = fields[2]
        if (fields.size >= 4) {
            try {
                durationMs = fields[3].toLong()
            } catch (e: NumberFormatException) {
                durationMs = UNKNOWN_DURATION_MS
            }
        }
        if (fields.size >= 5 && fields[4].isNotEmpty()) {
            try {
                val decoded = String(
                    Base64.getDecoder().decode(fields[4]),
                    StandardCharsets.UTF_8
                )
                // A corrupt raw field costs the comparison, never the entry.
                if (decoded.trim { it <= ' ' }.isNotEmpty()) rawText = decoded
            } catch (e: IllegalArgumentException) {
                rawText = null
            }
        }
        var originalText: String? = null
        if (fields.size >= 6 && fields[5].isNotEmpty()) {
            try {
                val decoded = String(
                    Base64.getDecoder().decode(fields[5]),
                    StandardCharsets.UTF_8
                )
                // A corrupt original field costs the original, never the entry.
                if (decoded.trim { it <= ' ' }.isNotEmpty()) originalText = decoded
            } catch (e: IllegalArgumentException) {
                originalText = null
            }
        }
        var substitutions: String? = null
        if (fields.size >= 7 && fields[6].isNotEmpty()) {
            try {
                val decoded = String(
                    Base64.getDecoder().decode(fields[6]),
                    StandardCharsets.UTF_8
                )
                // A corrupt substitutions field costs the pairs, never the entry.
                if (decoded.trim { it <= ' ' }.isNotEmpty()) substitutions = decoded
            } catch (e: IllegalArgumentException) {
                substitutions = null
            }
        }
        return Entry(
            timestamp, text, surface, durationMs, rawText, originalText, substitutions,
            state
        )
    }

    /** Writes the whole history; returns the write's outcome
     *  (AGENTS section 19). A null dir writes nothing and reports
     *  false, like any other failed write. */
    private fun write(filesDir: File?, entries: List<Entry>): Boolean {
        if (filesDir == null) return false
        val sb = StringBuilder()
        for (entry in entries) {
            sb.append(entry.timestampMillis).append('\t')
                .append(
                    Base64.getEncoder().encodeToString(
                        entry.text.toByteArray(StandardCharsets.UTF_8)
                    )
                )
            if (entry.surface != null || entry.durationMs != UNKNOWN_DURATION_MS
                || entry.rawText != null || entry.originalText != null
                || entry.substitutions != null || entry.state != null
            ) {
                sb.append('\t').append(entry.surface ?: "")
                if (entry.durationMs != UNKNOWN_DURATION_MS || entry.rawText != null
                    || entry.originalText != null || entry.substitutions != null
                    || entry.state != null
                ) {
                    // The duration slot stays (empty when unknown) whenever
                    // a raw text follows, so the fields stay positional.
                    sb.append('\t')
                    if (entry.durationMs != UNKNOWN_DURATION_MS) {
                        sb.append(entry.durationMs)
                    }
                    if (entry.rawText != null || entry.originalText != null
                        || entry.substitutions != null || entry.state != null
                    ) {
                        // The raw slot likewise stays (empty when absent)
                        // whenever a later field follows, and so does the
                        // original slot before the substitutions.
                        sb.append('\t')
                        if (entry.rawText != null) {
                            sb.append(
                                Base64.getEncoder().encodeToString(
                                    entry.rawText.toByteArray(StandardCharsets.UTF_8)
                                )
                            )
                        }
                        if (entry.originalText != null || entry.substitutions != null
                            || entry.state != null
                        ) {
                            sb.append('\t')
                            if (entry.originalText != null) {
                                sb.append(
                                    Base64.getEncoder().encodeToString(
                                        entry.originalText.toByteArray(StandardCharsets.UTF_8)
                                    )
                                )
                            }
                            if (entry.substitutions != null || entry.state != null) {
                                // The substitutions slot likewise stays
                                // (empty when absent) before the state.
                                sb.append('\t')
                                if (entry.substitutions != null) {
                                    sb.append(
                                        Base64.getEncoder().encodeToString(
                                            entry.substitutions.toByteArray(
                                                StandardCharsets.UTF_8
                                            )
                                        )
                                    )
                                }
                                if (entry.state != null) {
                                    sb.append('\t').append(entry.state)
                                }
                            }
                        }
                    }
                }
            }
            sb.append('\n')
        }
        return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString())
    }
}
