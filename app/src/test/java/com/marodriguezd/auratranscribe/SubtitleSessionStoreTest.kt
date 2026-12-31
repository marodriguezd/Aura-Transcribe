package com.marodriguezd.auratranscribe

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Piece 4 (S6, design H2): the subtitle session's dump — sidecar as
 * the complete, authorized session plus its history entry — and the
 * sidecar life cycle (self-healing sweep, graceful degradation when
 * the sidecar is missing). The service seam that calls
 * [SubtitleSessionStore.recordSession] at session close is
 * discipline + device, like the rest of the service layer (M6).
 */
class SubtitleSessionStoreTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("subtitle-sessions").toFile()
    }

    @After
    fun tearDown() {
        deleteRecursively(dir)
    }

    private fun deleteRecursively(file: File?) {
        if (file == null || !file.exists()) return
        val children = file.listFiles()
        if (children != null) {
            for (child in children) deleteRecursively(child)
        }
        file.delete()
    }

    private fun cue(startMs: Long, endMs: Long, text: String): SrtFormatter.Cue {
        return SrtFormatter.Cue(startMs, endMs, text)
    }

    @Test
    fun recordSessionWritesSidecarAndHistoryEntry() {
        val cues = listOf(
            cue(0L, 1_200L, "Primera frase de la sesión."),
            cue(1_200L, 2_600L, "Segunda frase, ya traducida.")
        )

        val landed = SubtitleSessionStore.recordSession(dir, 5_000L, 2_600L, cues)

        assertTrue(landed)
        assertTrue(SubtitleSessionStore.exists(dir, 5_000L))
        val entries = DictationHistory.load(dir)
        assertEquals(1, entries.size)
        val entry = entries[0]
        assertEquals(5_000L, entry.timestampMillis)
        assertEquals(DictationHistory.SURFACE_SUBTITLES, entry.surface)
        assertEquals(2_600L, entry.durationMs)
        assertEquals(
            "Primera frase de la sesión. Segunda frase, ya traducida.",
            entry.text
        )
        val session = SubtitleSessionStore.read(dir, 5_000L)
        assertNotNull(session)
        assertEquals(entry.text, session!!.text)
        assertEquals(2, session.cues.size)
        assertEquals(0L, session.cues[0].startMs)
        assertEquals(1_200L, session.cues[0].endMs)
        assertEquals("Primera frase de la sesión.", session.cues[0].text)
        assertEquals(1_200L, session.cues[1].startMs)
        assertEquals(2_600L, session.cues[1].endMs)
        assertEquals("Segunda frase, ya traducida.", session.cues[1].text)
    }

    @Test
    fun longSessionSurvivesWholeInTheSidecar() {
        // 60 cues of 50 chars: the joined text is far past the
        // history's 2 000-char cap, so the entry keeps only its
        // truncated face while the sidecar keeps the session whole.
        val cues = ArrayList<SrtFormatter.Cue>()
        val sentence = "Frase número del corpus de la sesión de subtítulos."
        for (i in 0 until 60) {
            cues.add(cue(i * 1_000L, (i + 1) * 1_000L, sentence))
        }
        val fullText = cues.joinToString(" ") { it.text!! }

        assertTrue(SubtitleSessionStore.recordSession(dir, 7_000L, 60_000L, cues))

        assertTrue(fullText.length > DictationHistory.MAX_TEXT_CHARS)
        val entry = DictationHistory.load(dir)[0]
        assertEquals(DictationHistory.MAX_TEXT_CHARS, entry.text.length)
        assertEquals(fullText.substring(0, DictationHistory.MAX_TEXT_CHARS), entry.text)
        val session = SubtitleSessionStore.read(dir, 7_000L)
        assertNotNull(session)
        assertEquals(fullText, session!!.text)
        assertEquals(60, session.cues.size)
    }

    @Test
    fun sweepDeletesOrphansAndKeepsLiveSidecars() {
        val cues = listOf(cue(0L, 1_000L, "Frase."))
        assertTrue(SubtitleSessionStore.recordSession(dir, 1_000L, 1_000L, cues))
        assertTrue(SubtitleSessionStore.recordSession(dir, 2_000L, 1_000L, cues))
        // A leftover that belongs to no entry at all.
        val stray = File(SubtitleSessionStore.dir(dir), "999999.json.tmp")
        stray.writeText("interrupted")

        val removed = SubtitleSessionStore.sweepOrphans(dir, listOf(1_000L))

        assertEquals(2, removed)
        assertTrue(SubtitleSessionStore.exists(dir, 1_000L))
        assertFalse(SubtitleSessionStore.exists(dir, 2_000L))
        assertFalse(stray.exists())
        assertNotNull(SubtitleSessionStore.read(dir, 1_000L))
    }

    @Test
    fun missingSidecarDegradesToPlainEntry() {
        // An entry recorded without its sidecar (lost, swept, never
        // written) loads as a normal history entry, and every store
        // read for it answers "nothing there" instead of failing.
        DictationHistory.record(
            dir, "Sesión sin acompañante", 3_000L,
            DictationHistory.SURFACE_SUBTITLES, 4_000L
        )

        val entries = DictationHistory.load(dir)
        assertEquals(1, entries.size)
        assertEquals("Sesión sin acompañante", entries[0].text)
        assertFalse(SubtitleSessionStore.exists(dir, 3_000L))
        assertNull(SubtitleSessionStore.read(dir, 3_000L))
        assertNull(SubtitleSessionStore.srt(dir, 3_000L))
    }

    @Test
    fun srtRendersFromTheSidecar() {
        val cues = listOf(
            cue(1_000L, 2_500L, "Hola a todos."),
            cue(2_500L, 4_000L, "Empezamos.")
        )
        assertTrue(SubtitleSessionStore.recordSession(dir, 9_000L, 4_000L, cues))

        val srt = SubtitleSessionStore.srt(dir, 9_000L)

        assertNotNull(srt)
        assertTrue(srt!!.contains("00:00:01,000 --> 00:00:02,500"))
        assertTrue(srt.contains("Hola a todos."))
        assertTrue(srt.contains("00:00:02,500 --> 00:00:04,000"))
        assertTrue(srt.contains("Empezamos."))
    }

    @Test
    fun blankSessionsRecordNothing() {
        assertFalse(
            SubtitleSessionStore.recordSession(dir, 1_000L, 0L, emptyList())
        )
        assertFalse(
            SubtitleSessionStore.recordSession(
                dir, 1_000L, 0L, listOf(cue(0L, 1_000L, "  "))
            )
        )
        assertTrue(DictationHistory.load(dir).isEmpty())
        assertFalse(SubtitleSessionStore.exists(dir, 1_000L))
    }

    @Test
    fun corruptSidecarReadsAsMissing() {
        val sidecarDir = SubtitleSessionStore.dir(dir)!!
        sidecarDir.mkdirs()
        File(sidecarDir, "4000.json").writeText("{not json")

        assertNull(SubtitleSessionStore.read(dir, 4_000L))
        assertNull(SubtitleSessionStore.srt(dir, 4_000L))
    }
}
