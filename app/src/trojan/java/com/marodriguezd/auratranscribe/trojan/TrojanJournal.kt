package com.marodriguezd.auratranscribe.trojan

/**
 * The recorder's refinement journal: the bridge between the two
 * funnels that see a dictation's refinement from opposite ends.
 * [PostProcessor] reports each completed request (and the local
 * harness's verdicts, keyed by the text they produced) as it
 * finishes; the surface's delivery funnel then takes the observation
 * matching the dictation it is recording, so the package's metadata
 * can state whether the LLM ran, which verdict it earned and how
 * long it took. Observations are consumed when taken: a text the
 * user dictates twice is two dictations, and each takes its own.
 *
 * Bounded on purpose (a debug tool must not grow without limit):
 * the newest [MAX_OBSERVATIONS] completions and [MAX_VERDICTS]
 * unconsumed verdicts are kept.
 */
class TrojanJournal {

    /** One completed refinement request, as reported at its funnel. */
    class Observation(
        val inputText: String?,
        val outputText: String?,
        val providerId: String?,
        val stageKind: String?,
        val verdict: String?,
        val error: String?,
        val elapsedMs: Long
    )

    private val pendingVerdicts = LinkedHashMap<String, String>()
    private val observations = ArrayDeque<Observation>()

    /** Notes a local verdict, keyed by the final text it produced. */
    @Synchronized
    fun noteVerdict(outputText: String?, verdict: String?) {
        if (outputText == null || verdict == null) return
        pendingVerdicts[outputText] = verdict
        while (pendingVerdicts.size > MAX_VERDICTS) {
            val eldest = pendingVerdicts.keys.iterator().next()
            pendingVerdicts.remove(eldest)
        }
    }

    /** Notes one completed request, attaching its pending verdict. */
    @Synchronized
    fun noteCompleted(
        inputText: String?,
        outputText: String?,
        providerId: String?,
        stageKind: String?,
        error: String?,
        elapsedMs: Long
    ) {
        val verdict = if (outputText != null) pendingVerdicts.remove(outputText) else null
        observations.addLast(
            Observation(inputText, outputText, providerId, stageKind, verdict, error, elapsedMs)
        )
        while (observations.size > MAX_OBSERVATIONS) observations.removeFirst()
    }

    /**
     * Takes the newest unconsumed observation for one dictation:
     * an exact (input, output) match first, then an input-only match
     * (whose output the delivery funnel rewrote — snippet expansion
     * — so the caller can flag the difference).
     *
     * A verdict still pending under the DELIVERED text is adopted
     * at this point, whichever side of the completion it was noted
     * on: the local harness notes its verdict after the request
     * completes, keyed by the text it finally delivered — the
     * refined text when accepted, the deterministic floor when it
     * fell back — and the segmented routes note only that verdict,
     * with no whole-text completion behind it. When no observation
     * matches at all, a pending verdict alone still yields the
     * refinement record (the route ran; its outcome is the point).
     * Null when the refinement never ran for this dictation.
     */
    @Synchronized
    fun take(inputText: String?, outputText: String?): TrojanRefinement? {
        var exact: Observation? = null
        var inputOnly: Observation? = null
        var inputOnlyIndex = -1
        var index = observations.size - 1
        while (index >= 0) {
            val observation = observations[index]
            if (observation.inputText == inputText) {
                if (observation.outputText == outputText) {
                    observations.removeAt(index)
                    exact = observation
                    break
                }
                if (inputOnly == null) {
                    inputOnly = observation
                    inputOnlyIndex = index
                }
            }
            index--
        }
        val observation = exact ?: inputOnly?.also {
            observations.removeAt(inputOnlyIndex)
        }
        val pendingVerdict =
            if (outputText != null) pendingVerdicts.remove(outputText) else null
        if (observation == null) {
            return if (pendingVerdict != null) {
                TrojanRefinement(null, null, pendingVerdict, null, 0L, outputText)
            } else {
                null
            }
        }
        val refinement = observation.toRefinement(outputDiffers = exact == null)
        if (refinement.verdict == null && pendingVerdict != null) {
            return TrojanRefinement(
                observation.providerId, observation.stageKind, pendingVerdict,
                observation.error, observation.elapsedMs, observation.outputText
            ).also { it.outputDiffers = refinement.outputDiffers }
        }
        return refinement
    }

    private fun Observation.toRefinement(outputDiffers: Boolean): TrojanRefinement {
        val refinement = TrojanRefinement(
            providerId, stageKind, verdict, error, elapsedMs, outputText
        )
        refinement.outputDiffers = outputDiffers
        return refinement
    }

    companion object {
        const val MAX_OBSERVATIONS = 32
        const val MAX_VERDICTS = 16
    }
}
