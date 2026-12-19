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

/**
 * The stats counter's auto-fit decision (Miguel's option A,
 * 2026-12-19): the lifetime count renders as one line of
 * displaySmall Syne — "<count> words" — beside the detail
 * column, and the size shrinks just enough for the measured
 * text to fit the slot the row leaves it, so the line never
 * wraps and never reaches the column, at any count. This
 * object is the decision only; StatsRow measures the text
 * and applies it.
 */
object HomeStatsFit {

    /**
     * The counter's floor: half the 36 sp displaySmall base.
     * At the floor the counter still holds twice the base
     * render's width, and it stays above the detail column's
     * largest register (bodyLarge, 16 sp), so the counter
     * remains the row's dominant voice however far it shrinks.
     * The floor binds only past counts no real history
     * reaches: the history is capped at 500 entries, each a
     * dictation of at most five minutes, and even that
     * lifetime ceiling — some 375,000 words — fits well
     * above the floor in the narrowest slots the row offers.
     */
    const val MIN_FONT_SIZE_SP: Float = 18f

    /**
     * The font size (sp) for a counter whose natural width at
     * [baseSizeSp] measures [measuredWidthPx] against a slot
     * of [availableWidthPx]: the base size while the text
     * fits, the base scaled by the width ratio when it does
     * not — glyph advances scale linearly with size, so the
     * scaled render measures the available width — and never
     * below [minSizeSp] nor above the base. A degenerate
     * measurement (no text measured, no slot, no base) keeps
     * the base size: there is nothing to fit against.
     */
    fun fontSizeSp(
        measuredWidthPx: Float,
        availableWidthPx: Float,
        baseSizeSp: Float,
        minSizeSp: Float = MIN_FONT_SIZE_SP,
    ): Float {
        if (measuredWidthPx <= 0f || availableWidthPx <= 0f || baseSizeSp <= 0f) {
            return baseSizeSp
        }
        if (measuredWidthPx <= availableWidthPx) return baseSizeSp
        val scaled = baseSizeSp * (availableWidthPx / measuredWidthPx)
        return scaled.coerceIn(minOf(minSizeSp, baseSizeSp), baseSizeSp)
    }
}
