package com.marodriguezd.auratranscribe

import java.util.Locale

/**
 * One completed LiteRT-LM generation's measurements, rendered in
 * the `key=value;…` shape the Models screen's stats line parses
 * (`tokens=…;prompt=…;ms=…;tps=…;model_bytes=…;backend=…`). The
 * numbers are measurements, never estimates of convenience:
 *
 *  - [fromBenchmark] carries the runtime's own counters
 *    (`Conversation.getBenchmarkInfo()`: prefill/decode token counts
 *    and the decode rate) when the runtime exposes them.
 *  - [fromOwnCounting] is the fallback when it does not: the wall
 *    time is this process's own clock and the token count is the
 *    number of reply messages the generation produced. Generation
 *    runs through the runtime's synchronous `sendMessage`, which
 *    returns exactly one completed message, so that count is 1 —
 *    a count of responses, not of decode steps. The prompt count
 *    is then unknown and the key is omitted (the parser defaults
 *    what it cannot read) rather than filled with a fabricated
 *    zero; and no decode rate exists on this path either —
 *    dividing a response count by the wall time would fabricate
 *    a tokens-per-second figure (the 0.1 tok/s the Models screen
 *    used to show), so the `tps` key is omitted the same way and
 *    [tokensPerSecond] is null.
 *
 * The string carries `backend=litert-cpu|litert-gpu` for the
 * backend that served the generation, and the Models stats line
 * reads that key with its own LiteRT-LM wording.
 */
data class LiteRtGenerationStats(
    val generatedTokens: Int,
    val promptTokens: Int?,
    val elapsedMs: Long,
    val tokensPerSecond: Double?,
    val gpuBacked: Boolean,
    val modelBytes: Long
) {

    /** The stats string (tps with one decimal, US locale, and
     *  omitted entirely when the generation carries no rate). */
    fun format(): String {
        val out = StringBuilder()
        out.append("tokens=").append(generatedTokens)
        if (promptTokens != null) {
            out.append(";prompt=").append(promptTokens)
        }
        out.append(";ms=").append(elapsedMs)
        if (tokensPerSecond != null) {
            out.append(";tps=").append(String.format(Locale.US, "%.1f", tokensPerSecond))
        }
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

        /** From this process's own clock and reply counting, when
         *  the runtime exposes no counters for the generation. The
         *  [streamedChunks] name is the M2 streaming era's: on the
         *  synchronous path the caller passes the one completed
         *  response it received. A reply count over a wall time is
         *  not a decode rate, so the rate stays null. */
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
                tokensPerSecond = null,
                gpuBacked = gpuBacked,
                modelBytes = modelBytes
            )

        private fun rate(tokens: Int, wallMs: Long): Double =
            if (wallMs > 0L) tokens * 1000.0 / wallMs else 0.0
    }
}
