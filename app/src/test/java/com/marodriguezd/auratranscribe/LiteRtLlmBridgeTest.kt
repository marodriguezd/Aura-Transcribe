package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The JVM-safe surface of the LiteRT-LM bridge (piece M2): the
 * routing predicate and every failure path that must answer without
 * touching the runtime — a wrong-extension or missing model must
 * never reach Engine construction, and a generate with nothing
 * loaded answers null, as the seam's contract requires.
 */
class LiteRtLlmBridgeTest {

    @Test
    fun litertlmFilesRouteToTheLitertEngine() {
        assertTrue(
            LiteRtLlmBridge.isLiteRtModel(
                "/data/llm_models/Qwen3.5-0.8B_mixed48_h1024.litertlm"
            )
        )
        assertTrue(LiteRtLlmBridge.isLiteRtModel("model.LITERTLM"))
        assertTrue(LiteRtLlmBridge.isLiteRtModel("  model.litertlm  "))
    }

    @Test
    fun everythingElseStaysOnTheGgufPath() {
        assertFalse(LiteRtLlmBridge.isLiteRtModel("/data/llm_models/model-q4_k_m.gguf"))
        assertFalse(LiteRtLlmBridge.isLiteRtModel("model.litertlm.bak"))
        assertFalse(LiteRtLlmBridge.isLiteRtModel(""))
        assertFalse(LiteRtLlmBridge.isLiteRtModel(null))
    }

    @Test
    fun loadModelRejectsBadPathsBeforeTouchingTheRuntime() {
        assertFalse(LiteRtLlmBridge.loadModel(null, 4, 1024))
        assertFalse(LiteRtLlmBridge.loadModel("   ", 4, 1024))
        assertFalse(LiteRtLlmBridge.loadModel("/data/llm_models/model.gguf", 4, 1024))
        assertFalse(
            LiteRtLlmBridge.loadModel(
                "/definitely/not/on/this/machine/model.litertlm", 4, 1024
            )
        )
    }

    @Test
    fun generateWithoutALoadAnswersNull() {
        LiteRtLlmBridge.unloadIfLoaded()
        assertNull(LiteRtLlmBridge.generate("system", "user", 128))
        assertNull(LiteRtLlmBridge.generate("system", "", 128))
        assertNull(LiteRtLlmBridge.generate("system", null, 128))
    }

    @Test
    fun statsAreNullUntilAGenerationCompletes() {
        // A fresh process has generated nothing; the bridge's static
        // state starts empty, and no other test in this class
        // completes a generation.
        assertNull(LiteRtLlmBridge.lastGenerationStats())
    }

    @Test
    fun cancelAndUnloadAreSafeNoOpsWithoutAnEngine() {
        LiteRtLlmBridge.unloadIfLoaded()
        LiteRtLlmBridge.cancel()
        assertFalse(LiteRtLlmBridge.isEngineLoadedForTest())
    }
}
