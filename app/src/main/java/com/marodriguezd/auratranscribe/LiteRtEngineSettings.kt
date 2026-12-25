package com.marodriguezd.auratranscribe

import java.io.File

/**
 * How the seam's knobs land on the LiteRT-LM engine (piece M2). Pure
 * value + mapping, no Android or runtime types, so the mapping itself
 * is unit-testable on the JVM; [LiteRtLlmBridge] turns it into the
 * runtime's config objects.
 *
 * Knob mapping from the [PostProcessor.LocalLlmRunner] seam:
 *  - **threads** → `Backend.CPU(threadCount)`: the CPU backend takes
 *    the thread count directly (the deprecated `numOfThreads` is not
 *    used). On the GPU backend the knob has no counterpart and is
 *    simply not applied.
 *  - **context size** → `EngineConfig.maxNumTokens`: the runtime's
 *    context window is the sum of input and output tokens, the same
 *    quantity the llama.cpp context size bounds.
 *  - **max tokens** (per call, not held here) →
 *    `ConversationConfig.maxOutputToken`, clamped by the caller with
 *    the same [LocalLlmBridge.clampMaxTokens] the GGUF path uses.
 *
 * Both load-time values pass through the seam's own clamps
 * ([LocalLlmBridge.clampThreads] / [LocalLlmBridge.clampContextSize]),
 * so the two engines see the same effective values for the same
 * stored settings.
 */
data class LiteRtEngineSettings(
    val threadCount: Int,
    val maxNumTokens: Int,
    val backend: BackendPreference,
    val topK: Int,
    val topP: Double,
    val temperature: Double,
    val thinkingEnabled: Boolean,
    val thinkingBudgetTokens: Int
) {

    /** Which LiteRT-LM backend a load prefers. A GPU preference falls
     *  back to CPU when initialisation fails (the A059's Adreno has
     *  not yet proven the composite-op GPU export — M1 file §4); a CPU
     *  preference never escalates. */
    enum class BackendPreference { CPU, GPU }

    /**
     * The Jinja `extraContext` mirroring the thinking switch, for the
     * templates that read it. Mountain's on-device runs showed a Qwen
     * template can keep thinking with only the [ThinkingConfig] set,
     * so the bridge passes both, as Mountain does.
     */
    fun thinkingExtraContext(): Map<String, Any> =
        mapOf(EXTRA_CONTEXT_ENABLE_THINKING to thinkingEnabled)

    companion object {
        // Sampler: the GGUF engine's chain is top-p then temperature
        // with NO top-k stage (crates/aura-llm engine.rs:
        // SAMPLER_TOP_P 0.9, SAMPLER_TEMP 0.2). LiteRT-LM's sampler is
        // intrinsically top-k (its SamplerConfig requires topK > 0),
        // so the missing stage has to be given a number: 64 sits far
        // above the nucleus the top-p stage leaves at temperature
        // 0.2, so top-p remains the binding cut, as before. The seed
        // is not held here: SamplerConfig's own default (0, the
        // engine's) applies, as the GGUF chain sets no seed either.
        const val SAMPLER_TOP_K = 64
        const val SAMPLER_TOP_P = 0.9
        const val SAMPLER_TEMPERATURE = 0.2

        // Thinking: PARAMETERISED, value pending evidence. Miguel's
        // direction (2026-12-25) is budget 256 or off, decided by the
        // Mountain⁴ limits suite, which maps what the 0.20.1 API
        // exposes and measures time, loops and fidelity per variant
        // on the A059. Until that data lands, the stage ships with
        // thinking OFF — the post-processing prompts expect the
        // refined text only, and an unbounded think channel can loop
        // (M1 file) — with the budget parameterised at 256, the value
        // that turns on if the suite earns thinking a place. The API
        // carries both natively (ThinkingConfig(enableThinking,
        // thinkingTokenBudget)), so the suite's verdict will be a
        // change of these two defaults, not of the wiring.
        const val DEFAULT_THINKING_ENABLED = false
        const val DEFAULT_THINKING_BUDGET_TOKENS = 256

        const val EXTRA_CONTEXT_ENABLE_THINKING = "enable_thinking"

        /** The shipped settings; a load overrides only the two
         *  load-time knobs through [forLoad]. The backend preference
         *  is CPU: it is the backend the seam has always defaulted
         *  to, and the GPU export's behaviour on the A059's Adreno
         *  is M5's measurement to make, not M2's assumption. */
        val DEFAULT: LiteRtEngineSettings = LiteRtEngineSettings(
            threadCount = LocalLlmBridge.DEFAULT_THREADS,
            maxNumTokens = LocalLlmBridge.DEFAULT_CONTEXT_SIZE,
            backend = BackendPreference.CPU,
            topK = SAMPLER_TOP_K,
            topP = SAMPLER_TOP_P,
            temperature = SAMPLER_TEMPERATURE,
            thinkingEnabled = DEFAULT_THINKING_ENABLED,
            thinkingBudgetTokens = DEFAULT_THINKING_BUDGET_TOKENS
        )

        /** The settings for one load: the seam's threads and context
         *  size, clamped exactly as the GGUF path clamps them. */
        fun forLoad(threads: Int, contextSize: Int): LiteRtEngineSettings =
            DEFAULT.copy(
                threadCount = LocalLlmBridge.clampThreads(threads),
                maxNumTokens = LocalLlmBridge.clampContextSize(contextSize)
            )

        /**
         * Where the runtime may keep its compiled-kernel cache for
         * this model: the model's own directory (app-private, the
         * models live under `filesDir/llm_models`). Passing the
         * directory explicitly is the documented alternative to the
         * runtime's default of the same place.
         */
        fun cacheDirFor(modelPath: String): String? = File(modelPath).parent
    }
}
