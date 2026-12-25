package com.marodriguezd.auratranscribe

import java.util.Locale

/**
 * One completed LiteRT-LM generation's measurements, rendered in the
 * same `key=value;…` shape the native engine reports
 * (`tokens=…;prompt=…;ms=…;tps=…;gpu_layers=…;model_bytes=…`,
 * crates/aura-llm/src/lib.rs), so the Models screen's stats line
 * parses both engines' output with its one existing parser. The
 * numbers are measurements, never estimates of convenience:
 *
 *  - [fromBenchmark] carries the runtime's own counters
 *    (`Conversation.getBenchmarkInfo()`: prefill/decode token counts
 *    and the decode rate) when the runtime exposes them.
 *  - [fromOwnCounting] is the fallback when it does not: the wall
 *    time is this process's own clock and the token count is the
 *    number of streamed messages, which in this runtime is one
 *    emission per decode step. The prompt count is then unknown and
 *    the key is omitted (the parser defaults what it cannot read)
 *    rather than filled with a fabricated zero.
 *
 * `gpu_layers` is a llama.cpp concept (layers offloaded to Vulkan)
 * with no LiteRT-LM counterpart; in its place the string carries
 * `backend=litert-cpu|litert-gpu`, and the Models stats line reads
 * that key with its own LiteRT-LM wording (M3, which also retired
 * the CPU/Vulkan selector for this path in the engine section).
 */
data class LiteRtGenerationStats(
    val generatedTokens: Int,
    val promptTokens: Int?,
    val elapsedMs: Long,
    val tokensPerSecond: Double,
    val gpuBacked: Boolean,
    val modelBytes: Long
) {

    /** The stats string, in the native engine's format (tps with one
     *  decimal, US locale, as Rust's `{:.1}` renders it). */
    fun format(): String {
        val out = StringBuilder()
        out.append("tokens=").append(generatedTokens)
        if (promptTokens != null) {
            out.append(";prompt=").append(promptTokens)
        }
        out.append(";ms=").append(elapsedMs)
        out.append(";tps=").append(String.format(Locale.US, "%.1f", tokensPerSecond))
        out.append(";model_bytes=").append(modelBytes)
        out.append(";backend=").append(if (gpuBacked) "litert-gpu" else "litert-cpu")
        return out.toString()
    }

    companion object {

        /** From the runtime's own benchmark counters. The decode rate
         *  is the runtime's; if it reports none (a generation too
         *  short to rate), the rate falls back to this process's own
         *  wall-clock division of the same counted tokens. */
        fun fromBenchmark(
            decodeTokens: Int,
            prefillTokens: Int,
            decodeTokensPerSecond: Double,
            wallMs: Long,
            gpuBacked: Boolean,
            modelBytes: Long
        ): LiteRtGenerationStats {
            val tps = if (decodeTokensPerSecond > 0.0) {
                decodeTokensPerSecond
            } else {
                rate(decodeTokens, wallMs)
            }
            return LiteRtGenerationStats(
                generatedTokens = decodeTokens,
                promptTokens = prefillTokens,
                elapsedMs = wallMs,
                tokensPerSecond = tps,
                gpuBacked = gpuBacked,
                modelBytes = modelBytes
            )
        }

        /** From this process's own clock and stream counting, when
         *  the runtime exposes no counters for the generation. */
        fun fromOwnCounting(
            streamedChunks: Int,
            wallMs: Long,
            gpuBacked: Boolean,
            modelBytes: Long
        ): LiteRtGenerationStats =
            LiteRtGenerationStats(
                generatedTokens = streamedChunks,
                promptTokens = null,
                elapsedMs = wallMs,
                tokensPerSecond = rate(streamedChunks, wallMs),
                gpuBacked = gpuBacked,
                modelBytes = modelBytes
            )

        private fun rate(tokens: Int, wallMs: Long): Double =
            if (wallMs > 0L) tokens * 1000.0 / wallMs else 0.0
    }
}
