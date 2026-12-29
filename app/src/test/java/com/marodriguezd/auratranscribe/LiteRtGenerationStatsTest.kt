package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The LiteRT-LM generation stats render in the native engine's
 * key=value shape, so the Models screen's one parser reads both
 * engines (piece M2). The runtime's own counters are preferred; the
 * own-counting fallback omits what it cannot measure instead of
 * filling it in.
 */
class LiteRtGenerationStatsTest {

    @Test
    fun benchmarkStatsRenderInTheNativeShape() {
        val stats = LiteRtGenerationStats.fromBenchmark(
            decodeTokens = 120,
            prefillTokens = 340,
            decodeTokensPerSecond = 42.34,
            wallMs = 2_900L,
            gpuBacked = false,
            modelBytes = 486_539_264L
        )
        assertEquals(
            "tokens=120;prompt=340;ms=2900;tps=42.3;model_bytes=486539264;backend=litert-cpu",
            stats.format()
        )
    }

    @Test
    fun gpuBackedGenerationNamesTheGpuBackend() {
        val stats = LiteRtGenerationStats.fromBenchmark(
            decodeTokens = 10,
            prefillTokens = 20,
            decodeTokensPerSecond = 30.0,
            wallMs = 333L,
            gpuBacked = true,
            modelBytes = 1L
        )
        assertTrue(stats.format().contains("backend=litert-gpu"))
    }

    @Test
    fun aZeroRuntimeRateFallsBackToTheWallClockDivision() {
        val stats = LiteRtGenerationStats.fromBenchmark(
            decodeTokens = 50,
            prefillTokens = 10,
            decodeTokensPerSecond = 0.0,
            wallMs = 2_000L,
            gpuBacked = false,
            modelBytes = 7L
        )
        // 50 tokens over 2000 ms of this process's own clock.
        assertTrue(stats.format().contains("tps=25.0"))
    }

    @Test
    fun ownCountingOmitsTheUnknownPromptCountAndRate() {
        val stats = LiteRtGenerationStats.fromOwnCounting(
            streamedChunks = 80,
            wallMs = 4_000L,
            gpuBacked = false,
            modelBytes = 486_539_264L
        )
        val rendered = stats.format()
        assertEquals(
            "tokens=80;ms=4000;model_bytes=486539264;backend=litert-cpu",
            rendered
        )
        assertFalse(rendered.contains("prompt="))
        assertFalse(rendered.contains("tps"))
    }

    @Test
    fun ownCountingCarriesNoRate() {
        val stats = LiteRtGenerationStats.fromOwnCounting(
            streamedChunks = 1,
            wallMs = 10_000L,
            gpuBacked = false,
            modelBytes = 0L
        )
        // One response over ten seconds is not 0.1 tokens/s: the
        // count is of responses, not of decode steps.
        assertEquals(null, stats.tokensPerSecond)
        assertFalse(stats.format().contains("tps"))
    }

    @Test
    fun aZeroLengthOwnCountingGenerationStillOmitsTheRate() {
        val stats = LiteRtGenerationStats.fromOwnCounting(
            streamedChunks = 0,
            wallMs = 0L,
            gpuBacked = false,
            modelBytes = 0L
        )
        assertFalse(stats.format().contains("tps"))
    }

    @Test
    fun benchmarkStatsKeepTheRuntimeRate() {
        val stats = LiteRtGenerationStats.fromBenchmark(
            decodeTokens = 120,
            prefillTokens = 340,
            decodeTokensPerSecond = 42.34,
            wallMs = 2_900L,
            gpuBacked = false,
            modelBytes = 486_539_264L
        )
        assertEquals(42.34, stats.tokensPerSecond!!, 0.0)
        assertTrue(stats.format().contains("tps=42.3"))
    }

    @Test
    fun aNullRateOmitsTheTpsSegmentEntirely() {
        val stats = LiteRtGenerationStats(
            generatedTokens = 5,
            promptTokens = null,
            elapsedMs = 250L,
            tokensPerSecond = null,
            gpuBacked = true,
            modelBytes = 9L
        )
        assertEquals(
            "tokens=5;ms=250;model_bytes=9;backend=litert-gpu",
            stats.format()
        )
    }
}
