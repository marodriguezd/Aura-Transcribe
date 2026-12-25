package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The router behind the production seam (piece M2): dispatch by
 * model file, generate/cancel following the loaded engine, unload
 * reaching both engines, and the stats line reading from whichever
 * engine generated last.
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
        llama: FakeRunner,
        liteRt: FakeRunner,
        llamaStats: () -> String? = { "llama-stats" },
        liteRtStats: () -> String? = { "litert-stats" }
    ): LocalLlmRouter = LocalLlmRouter(llama, liteRt, llamaStats, liteRtStats)

    @Test
    fun ggufAndNullPathsLoadThroughTheLlamaEngine() {
        val llama = FakeRunner()
        val liteRt = FakeRunner()
        val router = router(llama, liteRt)

        assertTrue(router.loadModel("/models/a.gguf", 4, 1024))
        assertTrue(router.loadModel(null, 4, 1024))
        assertEquals(2, llama.loads)
        assertEquals(0, liteRt.loads)
    }

    @Test
    fun litertlmPathsLoadThroughTheLitertEngine() {
        val llama = FakeRunner()
        val liteRt = FakeRunner()
        val router = router(llama, liteRt)

        assertTrue(router.loadModel("/models/Qwen3.5-0.8B_mixed48_h1024.litertlm", 4, 1024))
        assertEquals(0, llama.loads)
        assertEquals(1, liteRt.loads)
    }

    @Test
    fun generateAndCancelFollowTheMostRecentLoad() {
        val llama = FakeRunner(reply = "llama-reply")
        val liteRt = FakeRunner(reply = "litert-reply")
        val router = router(llama, liteRt)

        router.loadModel("/models/a.gguf", 4, 1024)
        assertEquals("llama-reply", router.generate("s", "u", 128))
        router.cancel()
        assertEquals(1, llama.cancels)
        assertEquals(0, liteRt.cancels)

        router.loadModel("/models/b.litertlm", 4, 1024)
        assertEquals("litert-reply", router.generate("s", "u", 128))
        router.cancel()
        assertEquals(1, liteRt.cancels)
    }

    @Test
    fun generateBeforeAnyLoadUsesTheLlamaDefault() {
        val llama = FakeRunner(reply = "llama-reply")
        val liteRt = FakeRunner(reply = "litert-reply")
        val router = router(llama, liteRt)
        assertEquals("llama-reply", router.generate("s", "u", 128))
        assertEquals(0, liteRt.generates)
    }

    @Test
    fun unloadIfLoadedReachesBothEngines() {
        val llama = FakeRunner()
        val liteRt = FakeRunner()
        val router = router(llama, liteRt)
        router.unloadIfLoaded()
        assertEquals(1, llama.unloads)
        assertEquals(1, liteRt.unloads)
    }

    @Test
    fun availabilityIsTheOrOfBothEngines() {
        val llama = FakeRunner(available = false)
        val liteRt = FakeRunner(available = true)
        assertTrue(router(llama, liteRt).isAvailable())
        liteRt.available = false
        assertFalse(router(llama, liteRt).isAvailable())
    }

    @Test
    fun statsComeFromTheEngineThatGeneratedLast() {
        val llama = FakeRunner(reply = "llama-reply")
        val liteRt = FakeRunner(reply = "litert-reply")
        val router = router(llama, liteRt)

        // Before any generation: the native engine's report, as the
        // stats line behaved before M2.
        assertEquals("llama-stats", router.lastGenerationStats())

        router.loadModel("/models/b.litertlm", 4, 1024)
        router.generate("s", "u", 128)
        assertEquals("litert-stats", router.lastGenerationStats())

        router.loadModel("/models/a.gguf", 4, 1024)
        router.generate("s", "u", 128)
        assertEquals("llama-stats", router.lastGenerationStats())
    }

    @Test
    fun aFailedGenerationDoesNotMoveTheStatsSource() {
        val llama = FakeRunner(reply = "llama-reply")
        val liteRt = FakeRunner(reply = null)
        val router = router(llama, liteRt)

        router.loadModel("/models/a.gguf", 4, 1024)
        router.generate("s", "u", 128)
        router.loadModel("/models/b.litertlm", 4, 1024)
        assertNull(router.generate("s", "u", 128))
        assertEquals("llama-stats", router.lastGenerationStats())
    }
}
