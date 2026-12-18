package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.home.HomeEntryGlyph
import com.marodriguezd.auratranscribe.ui.home.HomeHistoryFormat
import com.marodriguezd.auratranscribe.ui.home.HomePipelineState
import com.marodriguezd.auratranscribe.ui.home.HomeSetupState
import com.marodriguezd.auratranscribe.ui.home.HomeStatusBlock
import com.marodriguezd.auratranscribe.ui.home.HomeStatusPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The V1 status-zone contract (visual phase, DV-6.1): the zone is
 * the board's one slim line, and a problem grows it into the amber
 * protagonist card. The growth is keyed to exactly the states Home
 * already computes — an incomplete setup leads with the setup
 * card, an armed pipeline fix grows the pipeline card, and with no
 * fix armed the pipeline compresses into the slim line. Every
 * block list keeps every action the pre-V1 screen offered
 * reachable; this matrix is that parity argument, pinned.
 */
class HomeStatusPresentationTest {

    private val complete = HomeSetupState(
        modelDone = true, overlayDone = true, accessibilityDone = true
    )
    private val noModel = HomeSetupState(
        modelDone = false, overlayDone = true, accessibilityDone = true
    )
    private val noOverlay = HomeSetupState(
        modelDone = true, overlayDone = false, accessibilityDone = true
    )

    private val cleaned = HomePipelineState(statusRes = 1001, cleaned = true)
    private val rawQuiet = HomePipelineState(statusRes = 1002, cleaned = false)
    private val rawWithFix = HomePipelineState(
        statusRes = 1002, cleaned = false, fixLabelRes = 1003
    )

    @Test
    fun aCompleteSetupWithACleanPipelineIsOnlyTheSlimLine() {
        assertEquals(
            listOf(HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(complete, cleaned),
        )
    }

    @Test
    fun aCompleteSetupWithARawPipelineAndNoFixIsOnlyTheSlimLine() {
        // The probe window before the fix arms: still the slim
        // line, unlit dot, the raw sentence.
        assertEquals(
            listOf(HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(complete, rawQuiet),
        )
    }

    @Test
    fun anArmedPipelineFixGrowsTheAmberPipelineCard() {
        assertEquals(
            listOf(HomeStatusBlock.PIPELINE_CARD),
            HomeStatusPresentation.blocks(complete, rawWithFix),
        )
    }

    @Test
    fun anIncompleteSetupLeadsWithTheAmberSetupCard() {
        assertEquals(
            listOf(HomeStatusBlock.SETUP_CARD, HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(noModel, cleaned),
        )
        assertEquals(
            listOf(HomeStatusBlock.SETUP_CARD, HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(noOverlay, rawQuiet),
        )
    }

    @Test
    fun setupAndPipelineProblemsStackInZoneOrder() {
        assertEquals(
            listOf(HomeStatusBlock.SETUP_CARD, HomeStatusBlock.PIPELINE_CARD),
            HomeStatusPresentation.blocks(noModel, rawWithFix),
        )
    }

    @Test
    fun accessibilityAloneNeverBlocksTheSetupCard() {
        // complete is model && overlay (the state's own rule): an
        // accessibility gap on its own keeps the slim zone.
        val setup = HomeSetupState(
            modelDone = true, overlayDone = true, accessibilityDone = false
        )
        assertEquals(
            listOf(HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(setup, cleaned),
        )
    }

    @Test
    fun theLineDotIsLitExactlyWhenThePipelineCleans() {
        assertTrue(HomeStatusPresentation.lineLit(cleaned))
        assertFalse(HomeStatusPresentation.lineLit(rawQuiet))
        assertFalse(HomeStatusPresentation.lineLit(rawWithFix))
    }

    @Test
    fun theLineNamesTheActiveModelAheadOfTheSentence() {
        assertEquals(
            "Parakeet TDT 0.6B v3 Q4 · Your text comes out cleaned up",
            HomeStatusPresentation.lineText(
                "Parakeet TDT 0.6B v3 Q4", "Your text comes out cleaned up"
            ),
        )
    }

    @Test
    fun anUnknownModelNameLeavesTheSentenceAlone() {
        // No model yet, or a file the catalogue does not carry:
        // the line degrades to exactly the pre-V1.1 content — no
        // placeholder, no invented name.
        val sentence = "Your text comes out as-is"
        assertEquals(sentence, HomeStatusPresentation.lineText(null, sentence))
        assertEquals(sentence, HomeStatusPresentation.lineText("", sentence))
        assertEquals(sentence, HomeStatusPresentation.lineText("  ", sentence))
    }

    @Test
    fun thePipelineStateCarriesTheModelNameWithoutDisturbingTheMatrix() {
        // The name rides the state the zone already consumes; the
        // block matrix and the amber growth rule ignore it.
        val named = HomePipelineState(
            statusRes = 1001, cleaned = true, modelName = "Nemotron 3.5 Streaming 0.6B"
        )
        assertEquals(
            listOf(HomeStatusBlock.STATUS_LINE),
            HomeStatusPresentation.blocks(complete, named),
        )
        val namedWithFix = named.copy(fixLabelRes = 1003)
        assertEquals(
            listOf(HomeStatusBlock.PIPELINE_CARD),
            HomeStatusPresentation.blocks(complete, namedWithFix),
        )
        assertNull(HomePipelineState().modelName)
    }

    @Test
    fun theEntryGlyphFollowsTheProducingSurface() {
        assertEquals(
            HomeEntryGlyph.MARK,
            HomeHistoryFormat.glyphFor(DictationHistory.SURFACE_BUBBLE),
        )
        assertEquals(
            HomeEntryGlyph.NOTE,
            HomeHistoryFormat.glyphFor(DictationHistory.SURFACE_FILE),
        )
        assertEquals(
            HomeEntryGlyph.MIC,
            HomeHistoryFormat.glyphFor(DictationHistory.SURFACE_IME),
        )
        assertEquals(
            HomeEntryGlyph.MIC,
            HomeHistoryFormat.glyphFor(DictationHistory.SURFACE_POPUP),
        )
        assertEquals(
            HomeEntryGlyph.MIC,
            HomeHistoryFormat.glyphFor(DictationHistory.SURFACE_SERVICE),
        )
        assertEquals(HomeEntryGlyph.MIC, HomeHistoryFormat.glyphFor(null))
        assertEquals(HomeEntryGlyph.MIC, HomeHistoryFormat.glyphFor("future-surface"))
    }

    @Test
    fun theDurationRendersMinutesAndSeconds() {
        assertEquals("0:00", HomeHistoryFormat.durationText(0L))
        assertEquals("0:05", HomeHistoryFormat.durationText(5_000L))
        assertEquals("0:59", HomeHistoryFormat.durationText(59_900L))
        assertEquals("1:12", HomeHistoryFormat.durationText(72_000L))
        assertEquals("62:03", HomeHistoryFormat.durationText(3_723_000L))
    }

    @Test
    fun anUnmeasuredDurationRendersNothing() {
        assertNull(HomeHistoryFormat.durationText(DictationHistory.UNKNOWN_DURATION_MS))
        assertNull(HomeHistoryFormat.durationText(-42L))
    }
}
