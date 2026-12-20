package com.marodriguezd.auratranscribe

import android.content.Context
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.regex.Pattern

/**
 * On-device quick notes (the scratchpad Wispr Flow keeps, adapted): plain
 * text notes with a timestamp, stored in one marker-style file in
 * `filesDir()` through [MarkerFileHelper], exactly like
 * [DictationHistory] — no database, no SharedPreferences, no new
 * permissions, nothing leaves the device.
 *
 * Format: one line per note, newest first,
 * `<epochMillis>\t<base64(UTF-8 text)>`. Base64 keeps tabs and
 * newlines inside a note from breaking the line format, and malformed
 * lines are skipped on load instead of failing the whole store. The file
 * is capped at [MAX_ENTRIES] notes and each text at
 * [MAX_TEXT_CHARS] characters, so it stays small enough to rewrite
 * whole on every change. A note is identified by its timestamp: editing
 * keeps the original timestamp (and therefore its position), deleting
 * removes the line with that timestamp.
 *
 * Besides the Notes screen, the floating overlay records into this
 * store when a dictation ends on the clipboard (no usable text field):
 * the clipboard behaviour is unchanged, the text simply also lands here
 * so it is not lost when the clipboard is overwritten. Recording runs on
 * a shared single-thread executor and the whole load → modify → write
 * cycle is serialized under [STORE_LOCK], like the history.
 */
object NotesStore {
    const val FILE_NAME = MarkerStore.NOTES
    const val MAX_ENTRIES = 500
    const val MAX_TEXT_CHARS = 4000

    /** Serializes the load → modify → write cycle of every mutation. */
    private val STORE_LOCK = Any()

    /** One reusable writer thread for every recorded note. */
    private val STORE_EXECUTOR: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            val thread = Thread(runnable, "notes-store")
            thread.isDaemon = true
            thread
        }

    /** One stored note. */
    class Entry(
        @JvmField val timestampMillis: Long,
        @JvmField val text: String
    )

    /**
     * Records one note off the calling thread. Blank or null text is
     * ignored, so an empty dictation never creates an empty note.
     */
    @JvmStatic
    fun record(context: Context?, text: String?) {
        if (context == null || text == null || text.trim { it <= ' ' }.isEmpty()) return
        val appContext = context.applicationContext
        val copy = text
        STORE_EXECUTOR.execute {
            record(appContext.filesDir, copy, System.currentTimeMillis())
        }
    }

    /**
     * Synchronous variant used by [record] and by
     * tests: prepends the note, caps the list and rewrites the file.
     * Returns the stored entries, newest first.
     */
    @JvmStatic
    fun record(filesDir: File?, text: String?, nowMillis: Long): List<Entry> {
        synchronized(STORE_LOCK) {
            val entries = load(filesDir)
            if (text == null || text.trim { it <= ' ' }.isEmpty()) return entries
            var trimmed = text.trim { it <= ' ' }
            if (trimmed.length > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS)
            }
            entries.add(0, Entry(nowMillis, trimmed))
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.size - 1)
            }
            return if (write(filesDir, entries)) entries else load(filesDir)
        }
    }

    /**
     * Replaces the text of the note with the given timestamp, keeping the
     * timestamp (and its position in the list). A blank replacement or an
     * unknown timestamp changes nothing. Returns the stored entries.
     */
    @JvmStatic
    fun update(filesDir: File?, timestampMillis: Long, newText: String?): List<Entry> {
        synchronized(STORE_LOCK) {
            val entries = load(filesDir)
            if (newText == null || newText.trim { it <= ' ' }.isEmpty()) return entries
            var trimmed = newText.trim { it <= ' ' }
            if (trimmed.length > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS)
            }
            for (i in entries.indices) {
                if (entries[i].timestampMillis == timestampMillis) {
                    entries[i] = Entry(timestampMillis, trimmed)
                    return if (write(filesDir, entries)) entries else load(filesDir)
                }
            }
            return entries
        }
    }

    /** Removes the note with the given timestamp. Returns the stored entries. */
    @JvmStatic
    fun delete(filesDir: File?, timestampMillis: Long): List<Entry> {
        synchronized(STORE_LOCK) {
            val entries = load(filesDir)
            for (i in entries.indices) {
                if (entries[i].timestampMillis == timestampMillis) {
                    entries.removeAt(i)
                    return if (write(filesDir, entries)) entries else load(filesDir)
                }
            }
            return entries
        }
    }

    /** Loads the stored notes, newest first. Never null, never throws. */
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

    private fun parseLine(line: String?): Entry? {
        if (line == null) return null
        val tab = line.indexOf('\t')
        if (tab <= 0) return null
        val timestamp: Long
        try {
            timestamp = line.substring(0, tab).toLong()
        } catch (e: NumberFormatException) {
            return null
        }
        val encoded = line.substring(tab + 1)
        if (encoded.isEmpty()) return null
        try {
            val bytes = Base64.getDecoder().decode(encoded)
            val text = String(bytes, StandardCharsets.UTF_8)
            if (text.trim { it <= ' ' }.isEmpty()) return null
            return Entry(timestamp, text)
        } catch (e: IllegalArgumentException) {
            return null
        }
    }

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
                .append('\n')
        }
        return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString())
    }
}
