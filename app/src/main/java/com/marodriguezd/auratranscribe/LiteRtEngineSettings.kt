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
 *    quantity the seam's context size bounds.
 *  - **max tokens** (per call, not held here) →
 *    `ConversationConfig.maxOutputToken`, clamped by the caller with
 *    the seam's [LocalLlmRouter.clampMaxTokens].
 *
 * Both load-time values pass through the seam's own clamps
 * ([LocalLlmRouter.clampThreads] / [LocalLlmRouter.clampContextSize]),
 * so the engine sees the same effective values the stored settings
 * always produced.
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
     *  back to CPU when initialisation fails (the bridge's candidate
     *  list in [LiteRtLlmBridge] carries both, in that order); a CPU
     *  preference never escalates. GPU is the shipped preference —
     *  see [DEFAULT]. */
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
        // Sampler: the retired GGUF engine's chain was top-p then
        // temperature with NO top-k stage (its SAMPLER_TOP_P 0.9,
        // SAMPLER_TEMP 0.2). LiteRT-LM's sampler is intrinsically
        // top-k (its SamplerConfig requires topK > 0), so the
        // missing stage has to be given a number: 64 sits far above
        // the nucleus the top-p stage leaves at temperature 0.2, so
        // top-p remains the binding cut, as before. The seed is not
        // held here: SamplerConfig's own default (0, the engine's)
        // applies, as the GGUF chain set no seed either.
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
         *  is GPU first, with automatic fallback to CPU when GPU
         *  initialisation fails (the bridge's candidate list): the
         *  engine policy Miguel decided on 2026-12-26, mirroring
         *  Project Mountain's bridge, whose bench measured the same
         *  engine and model on this same A059 at 5.9 s on GPU
         *  against 9.6 s on CPU. There is no user-facing backend
         *  selector; ASR stays on its native CPU path, untouched. */
        val DEFAULT: LiteRtEngineSettings = LiteRtEngineSettings(
            threadCount = LocalLlmRouter.DEFAULT_THREADS,
            maxNumTokens = LocalLlmRouter.DEFAULT_CONTEXT_SIZE,
            backend = BackendPreference.GPU,
            topK = SAMPLER_TOP_K,
            topP = SAMPLER_TOP_P,
            temperature = SAMPLER_TEMPERATURE,
            thinkingEnabled = DEFAULT_THINKING_ENABLED,
            thinkingBudgetTokens = DEFAULT_THINKING_BUDGET_TOKENS
        )

        /** The settings for one load: the seam's threads and context
         *  size, passed through the seam's own clamps. */
        fun forLoad(threads: Int, contextSize: Int): LiteRtEngineSettings =
            DEFAULT.copy(
                threadCount = LocalLlmRouter.clampThreads(threads),
                maxNumTokens = LocalLlmRouter.clampContextSize(contextSize)
            )

        // Bench-only M5 backend switch (Residency front, design
        // §0.1/§3.5): the marker values of
        // MarkerStore.LITERT_BACKEND. Only the GPU value moves a
        // load off the shipped CPU preference; anything else —
        // absent included — parses to CPU, so the published build's
        // behaviour is the default everywhere this marker is not
        // deliberately written (the bench spinner in
        // PostProcessSettingsActivity).
        const val BACKEND_MARKER_GPU = "gpu"
        const val BACKEND_MARKER_CPU = "cpu"

        /** Parses the bench backend marker; unknown or absent
         *  values keep the shipped [BackendPreference.CPU]. */
        fun parseBackendPreferenceMarker(raw: String?): BackendPreference =
            if (raw != null && raw.trim() == BACKEND_MARKER_GPU) {
                BackendPreference.GPU
            } else {
                BackendPreference.CPU
            }

        /** The marker value a preference is stored under. */
        fun backendPreferenceMarkerValue(preference: BackendPreference): String =
            when (preference) {
                BackendPreference.GPU -> BACKEND_MARKER_GPU
                BackendPreference.CPU -> BACKEND_MARKER_CPU
            }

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
