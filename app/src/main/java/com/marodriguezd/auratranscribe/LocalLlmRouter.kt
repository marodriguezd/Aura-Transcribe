package com.marodriguezd.auratranscribe

/**
 * The production [PostProcessor.LocalLlmRunner]: routes the seam
 * between the two local engines that coexist from piece M2 until M4
 * retires the old path.
 *
 *  - `.gguf` models (and anything without the LiteRT extension,
 *    including a null path) go to the llama.cpp engine through
 *    [LocalLlmBridge] — the shipped behaviour, unchanged; it stays
 *    the default for everything the catalogue has served so far.
 *  - `.litertlm` models go to the LiteRT-LM engine through
 *    [LiteRtLlmBridge].
 *
 * The dispatch key is the model file itself, because the file is
 * what the user (or a pack) selected: no new setting or marker
 * chooses the engine, and the seam's callers neither know nor care
 * which engine serves a request. [generate], [cancel] follow the
 * engine of the most recent [loadModel]; [unloadIfLoaded] unloads
 * BOTH engines, since its callers (idle unload, memory trim,
 * post-processing switched off, active model deleted) mean "the
 * local LLM", whichever one is resident.
 *
 * The delegates and stats providers are constructor-injected so the
 * routing is unit-testable with fakes; production wires [PRODUCTION].
 */
class LocalLlmRouter(
    private val llamaRunner: PostProcessor.LocalLlmRunner,
    private val liteRtRunner: PostProcessor.LocalLlmRunner,
    private val llamaStats: () -> String?,
    private val liteRtStats: () -> String?
) : PostProcessor.LocalLlmRunner {

    @Volatile
    private var active: PostProcessor.LocalLlmRunner = llamaRunner

    @Volatile
    private var lastGenerator: PostProcessor.LocalLlmRunner? = null

    override fun isAvailable(): Boolean =
        llamaRunner.isAvailable() || liteRtRunner.isAvailable()

    override fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean {
        val target = if (LiteRtLlmBridge.isLiteRtModel(modelPath)) liteRtRunner else llamaRunner
        active = target
        return target.loadModel(modelPath, threads, contextSize)
    }

    override fun generate(systemPrompt: String?, userPrompt: String?, maxTokens: Int): String? {
        val result = active.generate(systemPrompt, userPrompt, maxTokens)
        if (result != null) {
            lastGenerator = active
        }
        return result
    }

    override fun cancel() {
        active.cancel()
    }

    override fun unloadIfLoaded() {
        llamaRunner.unloadIfLoaded()
        liteRtRunner.unloadIfLoaded()
    }

    /**
     * The stats line's source: whichever engine completed the last
     * generation in this process. Before any generation it is the
     * native engine's report (which is itself null until it
     * generates), preserving the pre-M2 behaviour exactly.
     */
    fun lastGenerationStats(): String? =
        if (lastGenerator === liteRtRunner) liteRtStats() else llamaStats()

    companion object {

        /** The llama.cpp delegate: the exact body the seam's
         *  production runner had before M2. */
        private val LLAMA_RUNNER: PostProcessor.LocalLlmRunner =
            object : PostProcessor.LocalLlmRunner {
                override fun isAvailable(): Boolean {
                    return LocalLlmBridge.isNativeAvailable()
                }

                override fun loadModel(
                    modelPath: String?,
                    threads: Int,
                    contextSize: Int
                ): Boolean {
                    return LocalLlmBridge.loadModel(modelPath, threads, contextSize)
                }

                override fun generate(
                    systemPrompt: String?,
                    userPrompt: String?,
                    maxTokens: Int
                ): String? {
                    return LocalLlmBridge.generate(systemPrompt, userPrompt, maxTokens)
                }

                override fun cancel() {
                    LocalLlmBridge.cancel()
                }

                override fun unloadIfLoaded() {
                    LocalLlmBridge.unloadIfLoaded()
                }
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
            llamaRunner = LLAMA_RUNNER,
            liteRtRunner = LITERT_RUNNER,
            llamaStats = { LocalLlmBridge.lastGenerationStats() },
            liteRtStats = { LiteRtLlmBridge.lastGenerationStats() }
        )
    }
}
