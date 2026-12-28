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
}
