package com.marodriguezd.auratranscribe

/**
 * The prompt editor's budget meter: how much of the local model's
 * context a profile body can claim, measured with the exact bound
 * the write path enforces. [PromptProfiles.write] refuses a body
 * whose worst-case assembled prompt — the body rendered against a
 * maximal dictation, per [NeuroSymbolicHarness] — exceeds
 * [NeuroSymbolicHarness.MAX_WORST_CASE_PROMPT_TOKENS]; the meter
 * runs that same computation over the text as typed, so the number
 * it shows is the number the store will judge. A character count
 * would lie in both directions: a placeholder-heavy body spends
 * far more than its length suggests (every `${output}` carries a
 * whole dictation), and the fixed assembly overhead rides on every
 * body, empty ones included.
 */
object PromptBudget {

    /** The cap the write path enforces, in worst-case tokens. */
    const val CAP_TOKENS: Int = NeuroSymbolicHarness.MAX_WORST_CASE_PROMPT_TOKENS

    /** The meter's temperature: calm, warming toward the cap, over. */
    enum class Band { CALM, WARM, OVER }

    /** The write path's own worst-case measure of [body]. */
    @JvmStatic
    fun worstCaseTokens(body: String?): Int =
        NeuroSymbolicHarness.worstCaseAssembledPromptTokens(body)

    /** Whether [body] would survive the store's bound as-is. */
    @JvmStatic
    fun fits(body: String?): Boolean =
        NeuroSymbolicHarness.promptBodyFitsLocalContext(body)

    /** The filled fraction of the cap, clamped to [0, 1] for the bar. */
    @JvmStatic
    fun fraction(body: String?): Double {
        val worst = worstCaseTokens(body)
        if (worst <= 0) return 0.0
        val filled = worst.toDouble() / CAP_TOKENS.toDouble()
        return if (filled > 1.0) 1.0 else filled
    }

    /**
     * The band for [body]: OVER past the cap, WARM from four fifths
     * of it (the largest storable body — 5,062 plain alphabetic
     * characters — sits exactly at the cap, so the warm zone is the
     * approach to it), CALM below.
     */
    @JvmStatic
    fun band(body: String?): Band {
        val worst = worstCaseTokens(body).toLong()
        val cap = CAP_TOKENS.toLong()
        return when {
            worst > cap -> Band.OVER
            worst * 5 >= cap * 4 -> Band.WARM
            else -> Band.CALM
        }
    }
}
