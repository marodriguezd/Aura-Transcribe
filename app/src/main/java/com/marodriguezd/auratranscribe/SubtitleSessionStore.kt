package com.marodriguezd.auratranscribe

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * Where a finished live-subtitle session is stored whole: one JSON
 * sidecar per session in `filesDir()/subtitle_sessions/`, named by the
 * epoch-millis timestamp its [DictationHistory] entry carries.
 *
 * The history's frozen format caps every entry's text at
 * [DictationHistory.MAX_TEXT_CHARS], which would silently mutilate a
 * real session (design H2, 2026-12-31), so the sidecar is the
 * authorized, complete session — full text plus the timed cues — and
 * the history entry (surface [DictationHistory.SURFACE_SUBTITLES]) is
 * only its face in the list: the entry's expansion reads the full text
 * from here, and the entry's export renders the session's .srt from
 * here. `last_subtitle_session.srt` stays as a cache of the most
 * recent session for the subtitle screen, never the source of truth.
 *
 * Life cycle, self-healing: [sweepOrphans] runs when the history
 * loads and deletes every file in the directory that is not a live
 * entry's sidecar, which covers both per-entry deletion and the
 * history's 500-entry eviction without touching either mechanism. An
 * entry whose sidecar is missing (never written, swept, lost) simply
 * behaves as a plain dictation: [read] and [srt] answer null and the
 * home card offers no expansion or export for it.
 *
 * Plain file IO over a caller-supplied `filesDir`, like
 * [DictationHistory]'s synchronous half, so the whole store is
 * JVM-testable; the write itself goes through [MarkerFileHelper]'s
 * atomic promote.
 */
object SubtitleSessionStore {
    const val DIR_NAME = "subtitle_sessions"

    private const val FORMAT_VERSION = 1

    /** One stored session: its complete text and its timed cues. */
    class Session(
        @JvmField val text: String,
        @JvmField val cues: List<SrtFormatter.Cue>
    )

    /** The sidecar directory under `filesDir`, or null without one. */
    @JvmStatic
    fun dir(filesDir: File?): File? {
        return if (filesDir == null) null else File(filesDir, DIR_NAME)
    }

    /** The sidecar file of the session recorded at [timestampMillis]. */
    @JvmStatic
    fun file(filesDir: File?, timestampMillis: Long): File? {
        val dir = dir(filesDir) ?: return null
        return File(dir, fileName(timestampMillis))
    }

    /** True when the session's sidecar is on disk. */
    @JvmStatic
    fun exists(filesDir: File?, timestampMillis: Long): Boolean {
        val file = file(filesDir, timestampMillis) ?: return false
        return file.isFile
    }

    /**
     * Records one finished session: the sidecar first (the complete
     * session), then the history entry that faces it. The entry is
     * recorded even when the sidecar write fails — the entry then
     * degrades to a plain dictation, by design — and a sidecar whose
     * entry never lands is an orphan the next sweep removes. The
     * entry's text is the cues' texts joined with spaces, capped by
     * the history like any other entry; the sidecar keeps it whole.
     * Returns true when the sidecar landed. Blank cues are skipped,
     * exactly as the .srt rendering skips them; a session with no
     * usable cue records nothing and returns false.
     */
    @JvmStatic
    fun recordSession(
        filesDir: File?,
        nowMillis: Long,
        durationMs: Long,
        cues: List<SrtFormatter.Cue>?
    ): Boolean {
        if (filesDir == null) return false
        val usable = SrtFormatter.usable(cues)
        if (usable.isEmpty()) return false
        val fullText = usable.joinToString(" ") { it.text!!.trim() }
        val sidecarWritten = write(filesDir, nowMillis, Session(fullText, usable))
        DictationHistory.record(
            filesDir, fullText, nowMillis,
            DictationHistory.SURFACE_SUBTITLES, durationMs
        )
        return sidecarWritten
    }

    /** Writes one session's sidecar atomically; false on any failure. */
    @JvmStatic
    fun write(filesDir: File?, timestampMillis: Long, session: Session): Boolean {
        val dir = dir(filesDir) ?: return false
        if (!dir.isDirectory && !dir.mkdirs()) return false
        return MarkerFileHelper.writeStringToFile(
            dir, fileName(timestampMillis), encode(session)
        )
    }

    /**
     * Reads one session's sidecar. Null when the file is missing,
     * unreadable or malformed — never throws, so a damaged sidecar
     * degrades its entry to a plain dictation instead of breaking
     * the history load.
     */
    @JvmStatic
    fun read(filesDir: File?, timestampMillis: Long): Session? {
        val dir = dir(filesDir) ?: return null
        val raw = MarkerFileHelper.readStringFromFile(
            dir, fileName(timestampMillis), null
        ) ?: return null
        return decode(raw)
    }

    /** The session rendered as a complete .srt, or null without one. */
    @JvmStatic
    fun srt(filesDir: File?, timestampMillis: Long): String? {
        val session = read(filesDir, timestampMillis) ?: return null
        val rendered = SrtFormatter.format(session.cues)
        return if (rendered.isEmpty()) null else rendered
    }

    /**
     * Deletes every file in the sidecar directory that is not the
     * sidecar of one of [liveTimestamps] — orphaned sidecars and any
     * interrupted-write leftovers alike; the directory holds nothing
     * else. Returns how many files were removed.
     */
    @JvmStatic
    fun sweepOrphans(filesDir: File?, liveTimestamps: Collection<Long>): Int {
        val dir = dir(filesDir) ?: return 0
        val children = dir.listFiles() ?: return 0
        val live = HashSet<String>()
        for (timestamp in liveTimestamps) live.add(fileName(timestamp))
        var removed = 0
        for (child in children) {
            if (child.isFile && !live.contains(child.name) && child.delete()) {
                removed++
            }
        }
        return removed
    }

    private fun fileName(timestampMillis: Long): String {
        return "$timestampMillis.json"
    }

    private fun encode(session: Session): String {
        val cues = JSONArray()
        for (cue in session.cues) {
            cues.put(
                JSONObject()
                    .put("start", cue.startMs)
                    .put("end", cue.endMs)
                    .put("text", cue.text ?: "")
            )
        }
        return JSONObject()
            .put("version", FORMAT_VERSION)
            .put("text", session.text)
            .put("cues", cues)
            .toString()
    }

    private fun decode(raw: String): Session? {
        val root: JSONObject
        try {
            root = JSONObject(raw)
        } catch (e: JSONException) {
            return null
        }
        val text = root.optString("text", "")
        if (text.trim().isEmpty()) return null
        val array = root.optJSONArray("cues") ?: return null
        val cues = ArrayList<SrtFormatter.Cue>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val cueText = item.optString("text", "")
            if (cueText.trim().isEmpty()) continue
            cues.add(
                SrtFormatter.Cue(
                    item.optLong("start", 0L),
                    item.optLong("end", 0L),
                    cueText
                )
            )
        }
        return if (cues.isEmpty()) null else Session(text, cues)
    }
}
