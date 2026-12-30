package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for wave 7's first-run migration (LENGUAJE.md
 * §3.17, Fase B), in the [RepoSource] pattern of the earlier
 * visual pieces: the properties no JVM seam can exercise — the
 * flow renders in Compose on the house dialog, the classic
 * layouts are gone from the activity, the shipped steps and
 * their order survive — are pinned against the sources. The
 * flow's logic (catalogues, packs, the download hand-off) keeps
 * its own suites and is not touched by this pass.
 */
class FirstRunVisualContractTest {

    private fun activitySource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/MainActivity.kt"
    )

    private fun dialogsSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/firstrun/FirstRunDialogs.kt"
    )

    @Test
    fun theFlowRendersOnTheHouseDialog() {
        // §3.17 Fase B: the first-run dialogs are the native
        // AuraDialog, with the brand mini-header (the mark in its
        // 40 dp acoustic well) the design names for the flow.
        val dialogs = dialogsSource()
        assertTrue(dialogs.contains("AuraDialog("))
        assertTrue(dialogs.contains("AuraAcousticChamber("))
        assertTrue(dialogs.contains("Modifier.size(40.dp)"))
        assertTrue(dialogs.contains("R.drawable.ic_aura_mark"))
        assertFalse(dialogs.contains("AlertDialog("))
        assertFalse(dialogs.contains("MaterialAlertDialogBuilder"))
    }

    @Test
    fun theChooserCardsAreElevatedMonolithsWithChipBadges() {
        // The three options (Lite, Standard, the recommended
        // pack) are MonolithElevated cards; the badge line rides
        // a static AuraChip and the pack subsection keeps its
        // divider and header below the two models.
        val dialogs = dialogsSource()
        assertTrue(dialogs.contains("tier = AuraSurfaceTier.MonolithElevated"))
        assertTrue(dialogs.contains("AuraChip("))
        assertTrue(dialogs.contains("AuraBlockDivider("))
        assertTrue(dialogs.contains("R.string.model_choice_pack_header"))
    }

    @Test
    fun theStyleStepKeepsItsFiveChipsWithCasualPreselected() {
        // The shipped chip row (Formal / Casual / Very casual /
        // Excited / Custom) survives the migration whole — the
        // design's «fila de 4» names the four built-in styles;
        // the Custom chip is part of the conserved flow — with
        // Casual checked first, as the classic group checked it.
        val dialogs = dialogsSource()
        assertTrue(dialogs.contains("PromptProfiles.FORMAL_ID"))
        assertTrue(dialogs.contains("PromptProfiles.CASUAL_ID"))
        assertTrue(dialogs.contains("PromptProfiles.VERY_CASUAL_ID"))
        assertTrue(dialogs.contains("PromptProfiles.EXCITED_ID"))
        assertTrue(dialogs.contains("StyleChips.CUSTOM_TAG"))
        assertTrue(
            dialogs.contains(
                "mutableStateOf<String?>(PromptProfiles.CASUAL_ID)"
            )
        )
    }

    @Test
    fun theActivityHostsTheFlowAndInflatesNoClassicLayout() {
        // The shell composes the host; the activity computes the
        // same states it computed for the views and no longer
        // inflates either first-run layout nor reads a chip
        // group — the layouts left the repo with this piece.
        val activity = activitySource()
        assertTrue(activity.contains("FirstRunDialogHost("))
        assertTrue(activity.contains("firstRunDialog = FirstRunDialog.Chooser("))
        assertTrue(activity.contains("firstRunDialog = FirstRunDialog.Style"))
        assertFalse(activity.contains("dialog_model_choice"))
        assertFalse(activity.contains("dialog_first_run_style"))
        assertFalse(activity.contains("ChipGroup"))
        assertFalse(activity.contains("firstRunStyleTag"))
    }

    @Test
    fun theShippedOrderSurvives() {
        // Behaviour parity: a model pick goes through the
        // notification-permission gate, a pack pick reaches the
        // style step (by way of the engine choice when the pack
        // has one), and the style step still resolves through
        // StyleChips.firstRunProfile on both of its exits.
        val activity = activitySource()
        assertTrue(activity.contains("selectedModelKey = key"))
        assertTrue(activity.contains("showFirstRunEngineChoice(resolved, chooser)"))
        assertTrue(activity.contains("StyleChips.firstRunProfile(tag, false)"))
        assertTrue(activity.contains("StyleChips.firstRunProfile(null, true)"))
        assertTrue(activity.contains("applyFirstRunStyle("))
    }
}
