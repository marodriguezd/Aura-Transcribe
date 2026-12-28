package com.marodriguezd.auratranscribe

/**
 * The production [PostProcessor.LocalLlmRunner]: the local LLM
 * stage's single bridge since piece M4 retired the llama.cpp path.
 * Every call dispatches directly to the LiteRT-LM engine through
 * [LiteRtLlmBridge] — `.litertlm` is the only model format the
 * stage accepts now, so there is no dispatch left to make: the
 * file the user (or a pack) selected is served by the one engine,
 * and the seam's callers neither know nor care which runtime that
 * is.
 *
 * This class is also the home of the seam's knob guardrails (the
 * thread / context / max-token clamps and their defaults): they
 * lived on the retired native bridge and bounded both engines, and
 * they now bound the one engine that remains, with the same
 * ranges, so the stored settings mean exactly what they meant.
 *
 * The delegate and the stats provider are constructor-injected so
 * the bridge is unit-testable with fakes; production wires
 * [PRODUCTION].
 */
class LocalLlmRouter(
    private val liteRtRunner: PostProcessor.LocalLlmRunner,
    private val liteRtStats: () -> String?
) : PostProcessor.LocalLlmRunner {

    override fun isAvailable(): Boolean = liteRtRunner.isAvailable()

    override fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean =
        liteRtRunner.loadModel(modelPath, threads, contextSize)

    override fun generate(systemPrompt: String?, userPrompt: String?, maxTokens: Int): String? =
        liteRtRunner.generate(systemPrompt, userPrompt, maxTokens)

    override fun cancel() {
        liteRtRunner.cancel()
    }

    override fun unloadIfLoaded() {
        liteRtRunner.unloadIfLoaded()
    }

    /** The stats line's source: the engine's own report of its last
     *  completed generation in this process (null until it
     *  generates). */
    fun lastGenerationStats(): String? = liteRtStats()

    companion object {
        const val DEFAULT_THREADS = 4
        const val MIN_THREADS = 1
        const val MAX_THREADS = 8
        const val DEFAULT_CONTEXT_SIZE = DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE
        const val MIN_CONTEXT_SIZE = 512
        const val MAX_CONTEXT_SIZE = 4096

        /** The configured local context size since the maintainer's
         *  decision of 2026-12-28: fixed at the window maximum in
         *  every device tier, no longer resolved from the
         *  `pp_local_ctx` marker — a fixed window removes the engine
         *  reload a growing fit used to pay mid-process. */
        const val FIXED_CONTEXT_SIZE = 4096
        const val DEFAULT_MAX_TOKENS = 512
        const val MIN_MAX_TOKENS = 16
        const val MAX_MAX_TOKENS = 1024

        @JvmStatic
        fun clampThreads(threads: Int): Int {
            if (threads <= 0) return DEFAULT_THREADS
            return Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads))
        }

        @JvmStatic
        fun clampContextSize(contextSize: Int): Int {
            if (contextSize <= 0) return DEFAULT_CONTEXT_SIZE
            return Math.max(MIN_CONTEXT_SIZE, Math.min(MAX_CONTEXT_SIZE, contextSize))
        }

        @JvmStatic
        fun clampMaxTokens(maxTokens: Int): Int {
            if (maxTokens <= 0) return DEFAULT_MAX_TOKENS
            return Math.max(MIN_MAX_TOKENS, Math.min(MAX_MAX_TOKENS, maxTokens))
        }

        /** The LiteRT-LM delegate: a thin seam-shaped view of
         *  [LiteRtLlmBridge]'s static facade. */
        private val LITERT_RUNNER: PostProcessor.LocalLlmRunner =
            object : PostProcessor.LocalLlmRunner {
                override fun isAvailable(): Boolean {
                    return LiteRtLlmBridge.isAvailable()
                }

                override fun loadModel(
                    modelPath: String?,
                    threads: Int,
                    contextSize: Int
                ): Boolean {
                    return LiteRtLlmBridge.loadModel(modelPath, threads, contextSize)
                }

                override fun generate(
                    systemPrompt: String?,
                    userPrompt: String?,
                    maxTokens: Int
                ): String? {
                    return LiteRtLlmBridge.generate(systemPrompt, userPrompt, maxTokens)
                }

                override fun cancel() {
                    LiteRtLlmBridge.cancel()
                }

                override fun unloadIfLoaded() {
                    LiteRtLlmBridge.unloadIfLoaded()
                }
            }

        /** The instance the production seam runs by default. */
        val PRODUCTION: LocalLlmRouter = LocalLlmRouter(
            liteRtRunner = LITERT_RUNNER,
            liteRtStats = { LiteRtLlmBridge.lastGenerationStats() }
        )
    }
}
