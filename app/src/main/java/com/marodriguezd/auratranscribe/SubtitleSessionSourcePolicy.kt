package com.marodriguezd.auratranscribe

/**
 * Pieza 3 of the live-subtitle line (grill S7): the session's
 * translation source — fixed once, then defended for the rest of
 * the session.
 *
 * Until now the service re-resolved the source from every closed
 * sentence and let each new confident detection overwrite the
 * session's code in silence: if the audio changed language
 * mid-session, the translation quietly followed it. The grill
 * reverses that: the session stays in its language, and a
 * sustained detection of another one is announced once — no
 * silent holes, and no silent switch either.
 *
 * The policy is fed one observation per closed sentence, at
 * close, with the code [SourceLanguageResolver] produced for it
 * and whether that code is *confident*: a real determination —
 * the user-chosen source tag, the model language, or the lexicon
 * detection. The resolver's session-memory fallback is not one:
 * it only echoes the code already in force, so it can neither
 * fix the session source nor count as a deviation from it.
 *
 * Semantics:
 * - Before fixing, a confident resolution fixes the session
 *   source; a non-confident one passes through untouched (the
 *   session behaves exactly as it did without the policy).
 * - Once fixed, the source in force is always the fixed code —
 *   later detections never overwrite it. A confident detection
 *   in a different language counts as one deviation;
 *   [LANGUAGE_DEVIATION_FINALS] consecutive deviations fire the
 *   notice exactly once per session. A confident final back in
 *   the session language resets the count (a deviation is
 *   *sustained* — consecutive, never accumulated); a
 *   non-confident final neither counts nor resets.
 * - The fixing observation itself never counts as a deviation.
 *
 * The ASR is not this policy's business: Nemotron's streaming
 * autodetection keeps running as it does. What is fixed is the
 * translation source and the notice.
 */
class SubtitleSessionSourcePolicy {

    /** The session's fixed source code; null until fixed. */
    var fixedSource: String? = null
        private set

    private var consecutiveDeviations = 0
    private var noticeFired = false

    /** Whether the one-time deviation notice has already fired. */
    fun hasFiredNotice(): Boolean = noticeFired

    /**
     * Observes one closed sentence's source resolution.
     *
     * @param resolvedCode the code the resolver produced for
     * this final, or null when it produced none.
     * @param confident whether [resolvedCode] is a real
     * determination (user-chosen tag, model language or lexicon
     * detection) rather than the session-memory fallback.
     * @return the source code in force after this observation —
     * the fixed code once fixed; before that, [resolvedCode] as
     * it came in — and whether the deviation notice must fire
     * for this final.
     */
    fun observe(resolvedCode: String?, confident: Boolean): Observation {
        val fixed = fixedSource
        if (fixed == null) {
            if (confident && resolvedCode != null) {
                fixedSource = resolvedCode
            }
            return Observation(resolvedCode, fireNotice = false)
        }
        if (confident && resolvedCode != null) {
            if (resolvedCode == fixed) {
                consecutiveDeviations = 0
            } else {
                consecutiveDeviations++
                if (consecutiveDeviations >= LANGUAGE_DEVIATION_FINALS && !noticeFired) {
                    noticeFired = true
                    return Observation(fixed, fireNotice = true)
                }
            }
        }
        return Observation(fixed, fireNotice = false)
    }

    /** The outcome of one [observe] call. */
    data class Observation(
        /** The source code in force after the observation. */
        val sourceToUse: String?,
        /** True exactly once per session: when the notice must show. */
        val fireNotice: Boolean,
    )

    companion object {
        /**
         * Consecutive confidently-detected finals in another
         * language that fire the one-time notice. A design
         * constant of the piece (design L4), calibratable like
         * the subtitle delay — not a measured value.
         */
        const val LANGUAGE_DEVIATION_FINALS = 2
    }
}
