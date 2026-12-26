package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The knob mapping between the LocalLlmRunner seam and the
 * LiteRT-LM engine config (piece M2): the seam's clamps are the
 * router's own, the sampler carries the retired GGUF chain's
 * values with the top-k stage the runtime requires, and thinking
 * ships off with its budget parameterised, pending the Mountain⁴
 * limits-suite data (see LiteRtEngineSettings).
 */
class LiteRtEngineSettingsTest {

    @Test
    fun forLoadPassesThreadsAndContextThroughTheSeamClamps() {
        val settings = LiteRtEngineSettings.forLoad(threads = 6, contextSize = 2048)
        assertEquals(6, settings.threadCount)
        assertEquals(2048, settings.maxNumTokens)

        val clamped = LiteRtEngineSettings.forLoad(threads = 64, contextSize = 99_999)
        assertEquals(LocalLlmRouter.clampThreads(64), clamped.threadCount)
        assertEquals(LocalLlmRouter.clampContextSize(99_999), clamped.maxNumTokens)

        val floored = LiteRtEngineSettings.forLoad(threads = 0, contextSize = 1)
        assertEquals(LocalLlmRouter.clampThreads(0), floored.threadCount)
        assertEquals(LocalLlmRouter.clampContextSize(1), floored.maxNumTokens)
    }

    @Test
    fun defaultsAreTheShippedSeamDefaults() {
        val settings = LiteRtEngineSettings.DEFAULT
        assertEquals(LocalLlmRouter.DEFAULT_THREADS, settings.threadCount)
        assertEquals(LocalLlmRouter.DEFAULT_CONTEXT_SIZE, settings.maxNumTokens)
        // GPU first with automatic CPU fallback: Miguel's engine
        // policy of 2026-12-26, mirroring Project Mountain's bridge
        // (see LiteRtEngineSettings.DEFAULT).
        assertEquals(
            LiteRtEngineSettings.BackendPreference.GPU,
            settings.backend
        )
    }

    @Test
    fun samplerMirrorsTheGgufChainPlusTheRequiredTopK() {
        val settings = LiteRtEngineSettings.DEFAULT
        // The retired GGUF engine's chain: SAMPLER_TOP_P 0.9, SAMPLER_TEMP 0.2.
        assertEquals(0.9, settings.topP, 0.0)
        assertEquals(0.2, settings.temperature, 0.0)
        // The runtime's sampler requires topK > 0; 64 keeps top-p the
        // binding cut at temperature 0.2.
        assertEquals(64, settings.topK)
    }

    @Test
    fun thinkingShipsOffWithItsBudgetParameterised() {
        val settings = LiteRtEngineSettings.DEFAULT
        assertFalse(settings.thinkingEnabled)
        assertEquals(256, settings.thinkingBudgetTokens)
    }

    @Test
    fun thinkingExtraContextMirrorsTheSwitch() {
        assertEquals(
            mapOf("enable_thinking" to false),
            LiteRtEngineSettings.DEFAULT.thinkingExtraContext()
        )
        assertEquals(
            mapOf("enable_thinking" to true),
            LiteRtEngineSettings.DEFAULT.copy(thinkingEnabled = true).thinkingExtraContext()
        )
    }

    @Test
    fun benchBackendMarkerParsesGpuAndDefaultsEverythingElseToCpu() {
        // Bench-only M5 switch: only the exact GPU value moves a
        // load off the shipped preference.
        assertEquals(
            LiteRtEngineSettings.BackendPreference.GPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker("gpu")
        )
        assertEquals(
            LiteRtEngineSettings.BackendPreference.GPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker(" gpu ")
        )
        assertEquals(
            LiteRtEngineSettings.BackendPreference.CPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker("cpu")
        )
        assertEquals(
            LiteRtEngineSettings.BackendPreference.CPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker(null)
        )
        assertEquals(
            LiteRtEngineSettings.BackendPreference.CPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker("")
        )
        assertEquals(
            LiteRtEngineSettings.BackendPreference.CPU,
            LiteRtEngineSettings.parseBackendPreferenceMarker("vulkan")
        )
    }

    @Test
    fun benchBackendMarkerValueRoundTrips() {
        for (preference in LiteRtEngineSettings.BackendPreference.values()) {
            assertEquals(
                preference,
                LiteRtEngineSettings.parseBackendPreferenceMarker(
                    LiteRtEngineSettings.backendPreferenceMarkerValue(preference)
                )
            )
        }
    }

    @Test
    fun cacheDirIsTheModelsOwnDirectory() {
        assertEquals(
            "/data/user/0/com.marodriguezd.auratranscribe/files/llm_models",
            LiteRtEngineSettings.cacheDirFor(
                "/data/user/0/com.marodriguezd.auratranscribe/files/llm_models/" +
                    "Qwen3.5-0.8B_mixed48_h1024.litertlm"
            )
        )
    }
}
