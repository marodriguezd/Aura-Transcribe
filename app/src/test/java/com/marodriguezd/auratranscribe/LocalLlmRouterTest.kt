package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The router behind the production seam: the single bridge to the
 * LiteRT-LM engine since M4 retired the llama.cpp path. Every call
 * delegates to the one runner, the stats line reads the engine's
 * provider, and the seam's knob guardrails — moved here from the
 * retired native bridge — clamp with the same ranges.
 */
class LocalLlmRouterTest {

    private class FakeRunner(
        var available: Boolean = true,
        var loadResult: Boolean = true,
        var reply: String? = "ok"
    ) : PostProcessor.LocalLlmRunner {
        var loads = 0
        var generates = 0
        var cancels = 0
        var unloads = 0
        var lastPath: String? = null

        override fun isAvailable(): Boolean = available

        override fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean {
            loads++
            lastPath = modelPath
            return loadResult
        }

        override fun generate(
            systemPrompt: String?,
            userPrompt: String?,
            maxTokens: Int
        ): String? {
            generates++
            return reply
        }

        override fun cancel() {
            cancels++
        }

        override fun unloadIfLoaded() {
            unloads++
        }
    }

    private fun router(
        liteRt: FakeRunner,
        liteRtStats: () -> String? = { "litert-stats" }
    ): LocalLlmRouter = LocalLlmRouter(liteRt, liteRtStats)

    @Test
    fun loadsDelegateToTheOnlyEngine() {
        val liteRt = FakeRunner()
        val router = router(liteRt)

        assertTrue(router.loadModel("/models/Qwen3.5-0.8B_mixed48_h1024.litertlm", 4, 1024))
        assertTrue(router.loadModel(null, 4, 1024))
        assertEquals(2, liteRt.loads)
        assertEquals(null, liteRt.lastPath)
    }

    @Test
    fun generateAndCancelDelegateToTheOnlyEngine() {
        val liteRt = FakeRunner(reply = "litert-reply")
        val router = router(liteRt)

        router.loadModel("/models/b.litertlm", 4, 1024)
        assertEquals("litert-reply", router.generate("s", "u", 128))
        router.cancel()
        assertEquals(1, liteRt.generates)
        assertEquals(1, liteRt.cancels)
    }

    @Test
    fun generateBeforeAnyLoadUsesTheOnlyEngine() {
        val liteRt = FakeRunner(reply = "litert-reply")
        val router = router(liteRt)
        assertEquals("litert-reply", router.generate("s", "u", 128))
        assertEquals(1, liteRt.generates)
    }

    @Test
    fun unloadIfLoadedReachesTheOnlyEngine() {
        val liteRt = FakeRunner()
        val router = router(liteRt)
        router.unloadIfLoaded()
        assertEquals(1, liteRt.unloads)
    }

    @Test
    fun availabilityIsTheOnlyEngines() {
        val liteRt = FakeRunner(available = true)
        assertTrue(router(liteRt).isAvailable())
        liteRt.available = false
        assertFalse(router(liteRt).isAvailable())
    }

    @Test
    fun statsComeFromTheOnlyProvider() {
        val liteRt = FakeRunner()
        val router = router(liteRt)
        assertEquals("litert-stats", router.lastGenerationStats())
    }

    @Test
    fun configuredContextSizeIsFixedAtTheWindowMaximum() {
        // The maintainer's decision of 2026-12-28: the configured
        // local context window is fixed at 4,096 tokens in every
        // device tier, and the pp_local_ctx marker is no longer
        // read as a setting, so no stored value can change this.
        assertEquals(4096, LocalLlmRouter.FIXED_CONTEXT_SIZE)
        assertEquals(
            LocalLlmRouter.MAX_CONTEXT_SIZE,
            LocalLlmRouter.FIXED_CONTEXT_SIZE
        )
    }

    @Test
    fun parametersAreClampedToMobileGuardrails() {
        // The retired native bridge's clamp assertions, unchanged:
        // the guardrails moved to the router with the same ranges.
        assertEquals(4, LocalLlmRouter.clampThreads(-1))
        assertEquals(1, LocalLlmRouter.clampThreads(1))
        assertEquals(8, LocalLlmRouter.clampThreads(32))
        assertEquals(512, LocalLlmRouter.clampContextSize(128))
        assertEquals(4096, LocalLlmRouter.clampContextSize(16384))
        assertEquals(512, LocalLlmRouter.clampMaxTokens(0))
        assertEquals(16, LocalLlmRouter.clampMaxTokens(2))
        assertEquals(1024, LocalLlmRouter.clampMaxTokens(8192))
    }
}
