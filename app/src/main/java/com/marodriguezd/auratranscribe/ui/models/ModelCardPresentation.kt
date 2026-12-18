package com.marodriguezd.auratranscribe.ui.models

/**
 * The presentation reading of one model card (DV-6.6 · P1 «Tarjetas
 * con peso»), as pure data and pure policy so the piece's one written
 * rule is testable off-device:
 *
 * **The arc shows state/progress; the size is always a number.**
 *
 * The board's own trap, named in its concept note: a ring around a
 * size number invites reading the arc as the size — but an arc cannot
 * encode gigabytes (a 2.74 GB pack would need twice the arc of a
 * 1.38 GB one inside the same diameter). So the arc is a pure
 * function of the card's state and, while a download runs, of its
 * progress — [ModelRingPolicy.arcFraction] takes no size input at
 * all, and no code path may feed one in. The size lives only as
 * text: [ModelCardPresentation.centerLabel] returns the size label
 * in every state, and the ring badge renders it at the centre.
 */

/** The states a model card can be read in. */
enum class ModelCardState {
    /** Nothing of it is on the device. */
    AVAILABLE,

    /** Part of it is on the device (a pack missing a piece). */
    PARTIAL,

    /** A download of it is running. */
    DOWNLOADING,

    /** Its download finished and is being hash-verified. */
    VERIFYING,

    /** It is on the device, complete. */
    INSTALLED,

    /** Its last download failed (the app surfaces failures
     *  transiently today; the state exists so the grammar is total). */
    FAILED,
}

/** What the ring is asked to draw for one card. */
sealed interface ModelRingInput {
    data object Available : ModelRingInput

    /** [completeness] is a state reading in 0..1 (how much of the
     *  card's requirement is satisfied), never a size. */
    data class Partial(val completeness: Float) : ModelRingInput

    /** [percent] is the download's own 0..100, or -1 while the
     *  server has not reported a length. */
    data class Downloading(val percent: Int) : ModelRingInput

    data object Verifying : ModelRingInput

    data object Installed : ModelRingInput

    data object Failed : ModelRingInput
}

object ModelRingPolicy {

    /**
     * The arc fraction for one card: 0..1, or null when the state
     * has no honest fraction (an indeterminate download, the
     * verification pass) and the ring must show its track alone.
     */
    fun arcFraction(input: ModelRingInput): Float? = when (input) {
        ModelRingInput.Available -> 0f
        is ModelRingInput.Partial -> input.completeness.coerceIn(0f, 1f)
        is ModelRingInput.Downloading ->
            if (input.percent < 0) {
                null
            } else {
                (input.percent / 100f).coerceIn(0f, 1f)
            }
        ModelRingInput.Verifying -> null
        ModelRingInput.Installed -> 1f
        ModelRingInput.Failed -> 0f
    }

    /** The ring input a card in [state] asks for. */
    fun ringInput(
        state: ModelCardState,
        completeness: Float = 0f,
        percent: Int = -1,
    ): ModelRingInput = when (state) {
        ModelCardState.AVAILABLE -> ModelRingInput.Available
        ModelCardState.PARTIAL -> ModelRingInput.Partial(completeness)
        ModelCardState.DOWNLOADING -> ModelRingInput.Downloading(percent)
        ModelCardState.VERIFYING -> ModelRingInput.Verifying
        ModelCardState.INSTALLED -> ModelRingInput.Installed
        ModelCardState.FAILED -> ModelRingInput.Failed
    }

    /**
     * A pack's completeness as a state reading: a pack is two
     * required halves — its speech side (satisfied by any one of its
     * engines, per `ModelPacks.PackState.speechSatisfied`) and its
     * companion — so the reading is the satisfied halves over the
     * two. An unverified piece satisfies nothing (the pack
     * accounting counts it as missing). The reading is dimensionless
     * by construction: two packs of very different weights with the
     * same halves satisfied read identically.
     */
    fun packCompleteness(speechSatisfied: Boolean, companionInstalled: Boolean): Float =
        ((if (speechSatisfied) 1 else 0) + (if (companionInstalled) 1 else 0)) / 2f

    /** A pack's card state from its completeness reading. */
    fun packState(allInstalled: Boolean, completeness: Float): ModelCardState = when {
        allInstalled -> ModelCardState.INSTALLED
        completeness > 0f -> ModelCardState.PARTIAL
        else -> ModelCardState.AVAILABLE
    }
}

/**
 * Everything one model card renders, already resolved by the
 * activity: the card's [state], the readings the ring needs, and
 * the size as the label it is always shown as.
 */
data class ModelCardPresentation(
    val state: ModelCardState,
    val completeness: Float = 0f,
    val percent: Int = -1,
    val sizeLabel: String,
) {
    /** What the ring is asked to draw for this card. */
    fun ringInput(): ModelRingInput =
        ModelRingPolicy.ringInput(state, completeness, percent)

    /** The arc fraction for this card (see [ModelRingPolicy]). */
    fun arcFraction(): Float? = ModelRingPolicy.arcFraction(ringInput())

    /**
     * The number at the ring's centre: the size label, in every
     * state — idle, downloading, verifying, installed, failed. The
     * arc may change with the state; this text never changes its
     * meaning.
     */
    fun centerLabel(): String = sizeLabel
}
