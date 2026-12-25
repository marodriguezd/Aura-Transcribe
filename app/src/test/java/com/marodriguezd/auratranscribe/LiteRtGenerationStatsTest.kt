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
    fun ownCountingOmitsTheUnknownPromptCount() {
        val stats = LiteRtGenerationStats.fromOwnCounting(
            streamedChunks = 80,
            wallMs = 4_000L,
            gpuBacked = false,
            modelBytes = 486_539_264L
        )
        val rendered = stats.format()
        assertEquals(
            "tokens=80;ms=4000;tps=20.0;model_bytes=486539264;backend=litert-cpu",
            rendered
        )
        assertFalse(rendered.contains("prompt="))
    }

    @Test
    fun aZeroLengthGenerationRatesZeroRatherThanDividingByZero() {
        val stats = LiteRtGenerationStats.fromOwnCounting(
            streamedChunks = 0,
            wallMs = 0L,
            gpuBacked = false,
            modelBytes = 0L
        )
        assertTrue(stats.format().contains("tps=0.0"))
    }
}
