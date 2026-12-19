package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V2 Estilo surface
 * (DV-6.3 · E1 «Perfiles como tarjetas»), in the [RepoSource]
 * pattern of `HomeVisualContractTest`: the properties no JVM seam
 * can exercise — the cards' flat step, the active card's selection
 * fill, the fixed example strip, the edit and new-profile
 * entries — are pinned against the sources. The runtime-testable
 * logic (the editor's entry selection, the budget meter) has its
 * own suites (`StyleChipsTest`, `PromptBudgetTest`).
 */
class StyleVisualContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun profileCardsAreFlatAndTheOldCardIsGoneFromTheScreen() {
        // Every card on the screen — profile cards and the context
        // card alike — is the kit's flat register (the similarity
        // pass, 2026-12-19); the pre-visual AuraCard renders
        // nothing here any more.
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("AuraGlassSurface("))
        assertTrue(source.contains("flat = true"))
        assertFalse(source.contains("AuraCard("))
    }

    @Test
    fun titleIsTheT3RestRegister() {
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
    }

    @Test
    fun theResolvedCardIsTheProtagonist() {
        // The resolved profile's card is the protagonist by fill:
        // its flat step takes the house selection register — the
        // primaryContainer fill the bottom bar's selected block
        // wears — never a ring around the card, and no «Activo»
        // badge on top of the fill (Mountain's measured selection
        // is a container fill; its selected surfaces carry no
        // badge, the fill speaks). The description rides as the
        // card's own line for every profile, no longer folded into
        // the pill.
        val source = mainSource("ui/style/StyleScreen.kt")
        val card = source.substringAfter("private fun StylePresetCard")
            .substringBefore("@Preview")
        assertTrue(card.contains("flat = true"))
        assertTrue(card.contains("profile.resolved"))
        assertTrue(card.contains("MaterialTheme.colorScheme.primaryContainer"))
        assertFalse(card.contains(".border("))
        assertFalse(card.contains("R.string.pp_style_active_badge"))
        assertFalse(card.contains("AuraChip("))
        assertTrue(card.contains("stringResource(profile.descRes)"))
    }

    @Test
    fun everyCardShowsTheFixedExampleStrip() {
        // The strip pairs the one shared raw dictation line with the
        // profile's own pinned example — factory strings both, so
        // the card illustrates the profile and never pretends to
        // have run the user's dictation through it.
        val source = mainSource("ui/style/StyleScreen.kt")
        val card = source.substringAfter("private fun StylePresetCard")
            .substringBefore("@Preview")
        assertTrue(card.contains("R.string.pp_style_example_raw"))
        assertTrue(card.contains("stringResource(profile.exampleRes)"))
        assertTrue(card.contains("Icons.AutoMirrored.Filled.ArrowForward"))
    }

    @Test
    fun theContextCardSeparatesItsTwoModesWithTheKitsHairline() {
        // The refinement pass of 2026-12-19 (RF-1): the
        // context card groups two sections — the viewed
        // context's state with its manual «use this style»
        // action, and the automatic mode with its action and
        // its explanation — and they sat unseparated, one of
        // the blocks the maintainer named. The kit's block
        // hairline (the Appearance pattern) now divides the
        // two, below the manual action and above the automatic
        // one; the profile cards below are separate cards and
        // take none, and inside them the example strip keeps
        // its own container.
        val source = mainSource("ui/style/StyleScreen.kt")
        val card = source.substringAfter("text = state.activeText")
            .substringBefore("items(state.profiles")
        assertEquals(
            1,
            Regex("AuraBlockDivider\\(").findAll(card).count(),
        )
        val useAt = card.indexOf("onUseClick")
        val lineAt = card.indexOf("AuraBlockDivider(")
        val autoAt = card.indexOf("onAutoClick")
        assertTrue(useAt in 0 until lineAt)
        assertTrue(lineAt in 0 until autoAt)
        assertEquals(
            1,
            Regex("AuraBlockDivider\\(").findAll(source).count(),
        )
    }

    @Test
    fun editingOpensFromTheCustomCardAndNewSitsBelowTheStack() {
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("onEditProfile"))
        assertTrue(source.contains("profile.custom"))
        assertTrue(source.contains("R.string.pp_style_edit"))
        assertTrue(source.contains("onNewProfile"))
        assertTrue(source.contains("R.string.pp_style_new_profile"))
        // The custom flag is computed where the items are built,
        // from the one definition of a built-in id.
        val activity = mainSource("MainActivity.kt")
        assertTrue(activity.contains("custom = !PromptProfiles.isBuiltInId(id)"))
        assertTrue(activity.contains("PostProcessSettingsActivity.EXTRA_PROMPT_PROFILE_ID"))
        assertTrue(activity.contains("PostProcessSettingsActivity.EXTRA_PROMPT_OPEN_CUSTOM"))
    }

    @Test
    fun theEditorHonoursTheStyleScreenEntries() {
        // The editor's initial selection runs through the pure
        // entry rule, fed by the two intent extras — with no extras
        // (the Settings entries) the rule reduces to the selection
        // the editor always opened with.
        val source = mainSource("PostProcessSettingsActivity.kt")
        assertTrue(source.contains("StyleChips.editorEntrySelection("))
        assertTrue(source.contains("EXTRA_PROMPT_PROFILE_ID"))
        assertTrue(source.contains("EXTRA_PROMPT_OPEN_CUSTOM"))
    }

    @Test
    fun theEditorMeterRunsTheWritePathsOwnComputation() {
        // The budget meter under the prompt editor is driven by
        // PromptBudget — the harness's worst-case measure and cap,
        // the same numbers PromptProfiles.write enforces — and the
        // meter's views live in the layout beside the editor.
        val source = mainSource("PostProcessSettingsActivity.kt")
        assertTrue(source.contains("PromptBudget.worstCaseTokens(body)"))
        assertTrue(source.contains("PromptBudget.band(body)"))
        assertTrue(source.contains("R.string.pp_prompt_budget"))
        val layout = RepoSource.read(
            "app/src/main/res/layout/activity_post_process_settings.xml"
        )
        assertTrue(layout.contains("progress_prompt_budget"))
        assertTrue(layout.contains("txt_prompt_budget"))
    }
}
