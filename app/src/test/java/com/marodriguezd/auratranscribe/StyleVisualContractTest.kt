package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V2 Estilo surface
 * (DV-6.3 · E1 «Perfiles como tarjetas»), in the [RepoSource]
 * pattern of `HomeVisualContractTest`: the properties no JVM seam
 * can exercise — the profile cards' step (flat in the
 * similarity pass, glass since the approved visual reference of
 * 2026-12-24), the active card's selection fill, the fixed
 * example strip, the edit and new-profile entries — are pinned
 * against the sources. The runtime-testable
 * logic (the editor's entry selection, the budget meter) has its
 * own suites (`StyleChipsTest`, `PromptBudgetTest`).
 */
class StyleVisualContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun profileCardsAreMonolithAndTheOldCardIsGoneFromTheScreen() {
        // The profile cards wear the kit's glass register since
        // the approved visual reference (2026-12-24) superseded
        // the similarity pass's flat step for them; the context
        // summary card keeps the flat step, and the pre-visual
        // AuraCard renders nothing here any more.
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("AuraSurfaceTier.MonolithFlow"))
        assertFalse(source.contains("AuraCard("))
        val card = source.substringAfter("private fun StylePresetCard")
            .substringBefore("@Preview")
        assertFalse(card.contains("MonolithFlow"))
    }

    @Test
    fun titleIsTheT3RestRegister() {
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
    }

    @Test
    fun theResolvedCardIsTheProtagonist() {
        // The resolved profile's card is the protagonist. In
        // redesign A (2026-12-21) its selection was the fill
        // alone — the primaryContainer register the bottom bar's
        // selected block wears, no ring and no badge, Mountain's
        // measured container-fill selection. The closed design
        // (§3.4) supersedes that reading in wave 6: the card is
        // the elevated monolith, the unresolved cards ride the
        // tier's own fill with no role override, and the
        // resolved card keeps the fill and adds the affirmative
        // hairline and the small check beside its name, so the
        // state never depends on colour alone. The description
        // rides as the card's own line for every profile, no
        // longer folded into the pill.
        val source = mainSource("ui/style/StyleScreen.kt")
        val card = source.substringAfter("private fun StylePresetCard")
            .substringBefore("@Preview")
        assertFalse(card.contains("MonolithFlow"))
        assertTrue(card.contains("profile.resolved"))
        assertTrue(card.contains("MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(card.contains("Color.Unspecified"))
        assertTrue(card.contains("borderBrush"))
        assertTrue(card.contains("Icons.Filled.Check"))
        assertFalse(card.contains("R.string.pp_style_active_badge"))
        assertFalse(card.contains("AuraChip("))
        assertTrue(card.contains("stringResource(profile.descRes)"))
        // The example strip sinks into the well (§3.4).
        assertTrue(card.contains("AuraDesignTokens.Acoustic.Well"))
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
fun theSummaryBarIsFilledAndItsTwoModesSitBeneathIt() {
        // Redesign A (2026-12-21): the old context card — a grey
        // block holding a full primary button, a hairline and a
        // text button — is gone. The state is one filled summary
        // bar in the selection register (context, arrow, resolved
        // profile), and the two mode actions are quiet text
        // buttons in a row beneath it; the automatic mode's
        // four-line treatise went with the card (audit D0).
        val source = mainSource("ui/style/StyleScreen.kt")
        assertTrue(source.contains("containerColor = MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(source.contains("resolvedProfile"))
        assertFalse(source.contains("R.string.pp_style_auto_explains"))
        val bar = source.substringAfter("val resolvedProfile")
            .substringBefore("items(state.profiles")
        assertTrue(bar.contains("AuraTextButton("))
        assertTrue(bar.contains("onUseClick"))
        assertTrue(bar.contains("onAutoClick"))
        assertFalse(bar.contains("AuraButton("))
        assertFalse(bar.contains("AuraBlockDivider"))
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
