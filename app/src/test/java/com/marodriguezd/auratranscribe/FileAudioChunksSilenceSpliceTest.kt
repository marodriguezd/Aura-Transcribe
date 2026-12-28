package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The F2-P5 battery (2026-12-28) for the file flow's new pure pieces
 * in [FileAudioChunks]: the Kotlin port of the engine's
 * quietest-split search and the overlap splice that joins overlapped
 * chunk transcripts. The activity flow itself stays device-verified
 * (AGENTS.md §11.4); everything decidable without Android lives here.
 *
 * The split cases mirror, one for one, the Rust tests that pin
 * `audio::find_quietest_split` in `src/audio.rs`, so the port is
 * held to the original's own expectations.
 */
class FileAudioChunksSilenceSpliceTest {

    // ---- findQuietestSplit: the Rust battery, ported ----

    @Test
    fun splitReturnsToWhenWindowDoesNotFit() {
        val samples = FloatArray(100)
        assertEquals(100, FileAudioChunks.findQuietestSplit(samples, 0, 100))
    }

    @Test
    fun splitEmptyRangeReturnsTo() {
        assertEquals(0, FileAudioChunks.findQuietestSplit(FloatArray(0), 0, 0))
    }

    @Test
    fun splitFlatSignalReturnsFirstWindowCenter() {
        val samples = FloatArray(3200) { 1.0f }
        assertEquals(800, FileAudioChunks.findQuietestSplit(samples, 0, 3200))
    }

    @Test
    fun splitSelectsTheQuietestWindowCenter() {
        val samples = FloatArray(4800) { 1.0f }
        for (i in 1600 until 3200) samples[i] = 0.0f
        assertEquals(2400, FileAudioChunks.findQuietestSplit(samples, 0, 4800))
    }

    @Test
    fun splitScanIsBoundedToTheFromToWindow() {
        val samples = FloatArray(6400) { 1.0f }
        for (i in 4000 until 6400) samples[i] = 0.0f
        // The silence sits outside [0, 3200): the scan must not see it
        // and falls back to the first (flat) window's centre.
        assertEquals(800, FileAudioChunks.findQuietestSplit(samples, 0, 3200))
    }

    @Test
    fun splitHonoursANonZeroFrom() {
        val samples = FloatArray(6400) { 1.0f }
        for (i in 2400 until 4000) samples[i] = 0.0f
        // Windows start at 1600: [1600,3200) is half quiet, the fully
        // silent [2400,4000) window wins and its centre is 3200.
        assertEquals(3200, FileAudioChunks.findQuietestSplit(samples, 1600, 5600))
    }

    @Test
    fun splitFindsASyntheticPauseAtAKnownPosition() {
        // 2 s of tone, exactly one window (100 ms) of silence, 2 s of
        // tone, at 16 kHz: the only zero-energy window is the silent
        // one, and the split is its centre.
        val rate = 16000
        val silenceStart = rate * 2
        val silenceEnd = silenceStart + FileAudioChunks.QUIETEST_WINDOW_SAMPLES
        val samples = FloatArray(silenceEnd + rate * 2) { 0.8f }
        for (i in silenceStart until silenceEnd) samples[i] = 0.0f
        val split = FileAudioChunks.findQuietestSplit(samples, 0, samples.size)
        assertEquals((silenceStart + silenceEnd) / 2, split)
    }

    // ---- spliceOverlap ----

    @Test
    fun spliceRemovesAnExactDuplicate() {
        val kept = FileAudioChunks.spliceOverlap(
            "el zorro marrón salta sobre el perro",
            "salta sobre el perro y luego corre",
            12
        )
        assertEquals("y luego corre", kept)
    }

    @Test
    fun splicePrefersTheLongestMatch() {
        // k=3 fails ([uno,dos,tres] vs [dos,tres,cuatro]); k=2 holds.
        val kept = FileAudioChunks.spliceOverlap("uno dos tres", "dos tres cuatro", 12)
        assertEquals("cuatro", kept)
    }

    @Test
    fun spliceToleratesDifferentEdgePunctuationAndCase() {
        // The same words, re-heard with a capital and a comma where
        // the previous copy closed with a period: still one zone.
        val kept = FileAudioChunks.spliceOverlap(
            "quedamos de acuerdo.",
            "De acuerdo, seguimos con el plan",
            12
        )
        assertEquals("seguimos con el plan", kept)
    }

    @Test
    fun spliceKeepsTheKeptTextByteForByte() {
        // Only the duplicated prefix goes; what survives is next's
        // original text, casing and punctuation included.
        val kept = FileAudioChunks.spliceOverlap(
            "mirando el mar",
            "El mar, tranquilo y azul.",
            12
        )
        assertEquals("tranquilo y azul.", kept)
    }

    @Test
    fun spliceFailsOpenWithoutADuplicate() {
        val next = "qué tal hoy"
        assertEquals(next, FileAudioChunks.spliceOverlap("hola mundo", next, 12))
    }

    @Test
    fun spliceIgnoresASingleSharedWord() {
        // The floor is two words: one shared word ("casa") is as
        // likely a fresh mention as a duplicate, so nothing is cut.
        val next = "casa nueva en el barrio"
        assertEquals(next, FileAudioChunks.spliceOverlap("vamos a casa", next, 12))
    }

    @Test
    fun spliceRespectsTheWordCap() {
        // The transcripts share three words, but a cap of two makes
        // the only in-cap candidate ([b,c] vs [a,b]) fail: fail open.
        val next = "a b c d"
        assertEquals(next, FileAudioChunks.spliceOverlap("x a b c", next, 2))
        assertEquals("d", FileAudioChunks.spliceOverlap("x a b c", next, 3))
    }

    @Test
    fun spliceHandlesEmptyTexts() {
        assertEquals("hola", FileAudioChunks.spliceOverlap("", "hola", 12))
        assertEquals("hola", FileAudioChunks.spliceOverlap(null, "hola", 12))
        assertEquals("", FileAudioChunks.spliceOverlap("hola", "", 12))
        assertEquals("", FileAudioChunks.spliceOverlap("hola", null, 12))
        assertEquals("", FileAudioChunks.spliceOverlap(null, null, 12))
        assertEquals("", FileAudioChunks.spliceOverlap("", "", 12))
    }

    @Test
    fun spliceOfAWhollyDuplicatedChunkIsEmpty() {
        // The whole chunk re-heard the previous tail: it contributes
        // nothing new, and the join drops the empty part.
        assertEquals(
            "",
            FileAudioChunks.spliceOverlap("todo esto ya sonó", "esto ya sonó", 12)
        )
    }

    @Test
    fun spliceNeverTouchesARepetitionPastThePrefix() {
        // R6's adversary, in its survivable form: the speaker really
        // does say the phrase twice inside the new chunk. Only the
        // prefix copy (the overlap duplicate) is spliced away; the
        // later, genuinely repeated instance is not the splice's to
        // touch and survives whole.
        val kept = FileAudioChunks.spliceOverlap(
            "y dijo es lo mismo",
            "es lo mismo y lo repito es lo mismo",
            12
        )
        assertEquals("y lo repito es lo mismo", kept)
    }

    @Test
    fun spliceJoinedOutputCarriesTheOverlapExactlyOnce() {
        // The end-to-end shape the pump relies on: previous kept
        // whole, next spliced, joined with the one space of always.
        val previous = "el informe quedó listo a las cinco"
        val next = "listo a las cinco y se envió"
        val joined = FileAudioChunks.joinTranscripts(
            listOf(previous, FileAudioChunks.spliceOverlap(previous, next, 12))
        )
        assertEquals("el informe quedó listo a las cinco y se envió", joined)
    }
}
