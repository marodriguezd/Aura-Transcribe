package com.marodriguezd.auratranscribe.ui.home

import androidx.annotation.StringRes
import com.marodriguezd.auratranscribe.DictationHistory

/** The setup checklist as done flags, one per step; the card stays
 *  until the two essentials (model and overlay) are both in place. */
data class HomeSetupState(
    val modelDone: Boolean,
    val overlayDone: Boolean,
    val accessibilityDone: Boolean,
) {
    val complete: Boolean get() = modelDone && overlayDone
}

/** The AI-cleanup card: its status line, whether it is the cleaned
 *  state (which the frame marks with the status pill), the label of
 *  the fix action once the activity's probe has armed one, and the
 *  active speech model's catalogue display name when one is known
 *  (null while unknown, and for a model the catalogue does not
 *  carry: the slim line then shows the sentence alone). */
data class HomePipelineState(
    @StringRes val statusRes: Int? = null,
    val cleaned: Boolean = false,
    @StringRes val fixLabelRes: Int? = null,
    val modelName: String? = null,
)

/** One block of the status zone under the hero, in render order. */
enum class HomeStatusBlock {
    /** The setup checklist, grown into the amber protagonist card. */
    SETUP_CARD,

    /** The pipeline card, grown into the amber protagonist card. */
    PIPELINE_CARD,

    /** The slim status line: the pipeline's one status sentence. */
    STATUS_LINE,
}

/**
 * How the status zone under the I2 hero (DV-6.1, visual phase V1)
 * renders the states Home already computes — pure presentation, no
 * new state: the zone is the board's one slim line, and a problem
 * grows that line into the amber protagonist card (a failure is a
 * state, T3). The growth is keyed to exactly the two problem shapes
 * the screen knows:
 *
 * - the setup is incomplete (a pack is missing, the overlay is not
 *   granted) — [HomeStatusBlock.SETUP_CARD] leads the zone, holding
 *   the checklist with its three step actions;
 * - the pipeline's fix action is armed (refinement cannot run as
 *   configured) — [HomeStatusBlock.PIPELINE_CARD] follows, holding
 *   the problem sentence and its fix button.
 *
 * With no fix armed, the pipeline compresses into
 * [HomeStatusBlock.STATUS_LINE]. Every block list keeps every
 * action the pre-V1 screen offered reachable in every state; only
 * the hierarchy and the materials change.
 */
object HomeStatusPresentation {

    /** The zone's blocks for a state pair, in render order. */
    fun blocks(setup: HomeSetupState, pipeline: HomePipelineState): List<HomeStatusBlock> =
        buildList {
            if (!setup.complete) add(HomeStatusBlock.SETUP_CARD)
            if (pipeline.fixLabelRes != null) {
                add(HomeStatusBlock.PIPELINE_CARD)
            } else {
                add(HomeStatusBlock.STATUS_LINE)
            }
        }

    /** The slim line's dot is lit exactly when the pipeline
     *  delivers the cleaned text; an unlit dot is the raw state. */
    fun lineLit(pipeline: HomePipelineState): Boolean = pipeline.cleaned

    /**
     * The slim line's text (DV-6.1): the active model's catalogue
     * name ahead of the pipeline's status sentence, joined by the
     * board's " · " separator — or the sentence alone when no name
     * is known, so the line never carries a placeholder name.
     */
    fun lineText(modelName: String?, statusSentence: String): String =
        if (modelName.isNullOrBlank()) statusSentence else "$modelName · $statusSentence"
}

/** The leading glyph of a history entry, by producing surface. */
enum class HomeEntryGlyph {
    /** The Aura waveform mark: the floating bubble's dictations. */
    MARK,

    /** A note glyph: file transcriptions. */
    NOTE,

    /** A microphone: the popup, the recognition service, the IME
     *  and entries recorded before surfaces were stored. */
    MIC,
}

/** Pure formatting for the history entries' board furniture. */
object HomeHistoryFormat {

    /** The entry chip's glyph for a stored surface tag. */
    fun glyphFor(surface: String?): HomeEntryGlyph = when (surface) {
        DictationHistory.SURFACE_BUBBLE -> HomeEntryGlyph.MARK
        DictationHistory.SURFACE_FILE -> HomeEntryGlyph.NOTE
        else -> HomeEntryGlyph.MIC
    }

    /**
     * The entry's duration as `m:ss`, or null when the surface did
     * not measure one ([DictationHistory.UNKNOWN_DURATION_MS] or
     * any negative value): the board shows a duration only when
     * there is a real one to show.
     */
    fun durationText(durationMs: Long): String? {
        if (durationMs < 0) return null
        val totalSeconds = durationMs / 1000
        val seconds = (totalSeconds % 60).toString().padStart(2, '0')
        return "${totalSeconds / 60}:$seconds"
    }
}
