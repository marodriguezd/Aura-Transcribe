package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V4 Modelos (DV-6.6 · P1
 * «Tarjetas con peso»), in the [RepoSource] pattern of the earlier
 * visual pieces: the properties no JVM seam can exercise — the
 * section cards' flat step (the similarity pass, 2026-12-19; the
 * model family moved to the glass register under the approved
 * visual reference, 2026-12-24, and the catalogue cards inside
 * dialogs keep the glass), the ring on every card family, the
 * protagonist download card, the policy's blindness to size —
 * are pinned against the sources. The runtime-testable half of
 * the rule has its own suite (`ModelRingPolicyTest`).
 */
class ModelsVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/models/ModelsScreen.kt"
    )

    private fun activitySource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/ModelsActivity.kt"
    )

    private fun installedCardSource(): String = screenSource()
        .substringAfter("private fun InstalledModelCard")
        .substringBefore("private fun DownloadCard")

    private fun downloadCardSource(): String = screenSource()
        .substringAfter("private fun DownloadCard")
        .substringBefore("private fun CatalogueCard")

    private fun catalogueCardSource(): String = screenSource()
        .substringAfter("private fun CatalogueCard")
        .substringBefore("private fun PlainLinkRow")

    @Test
    fun theSectionCardsAreFlowSteps() {
        // DV-1's furniture in the flow tier (the flat register
        // of the similarity pass, 2026-12-19, in the language's
        // terms): the kit's one surface at MonolithFlow — and
        // the old AuraCard containers stay gone from this screen.
        val source = screenSource()
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("tier = AuraSurfaceTier.MonolithFlow"))
        assertFalse(source.contains("AuraCard("))
        assertFalse(source.contains("GlassStrength"))
    }

    @Test
    fun theLanguageCardSeparatesItsTwoRowsWithTheKitsHairline() {
        // The refinement pass of 2026-12-19 (RF-1): the
        // language card groups two setting rows — the language
        // picker and the translate switch — the direct analogue
        // of Settings' Appearance pair (Tema / Idioma), and it
        // sat unseparated. The kit's block hairline now divides
        // the two, below the picker and above the switch row,
        // which keeps its own top air. The screen's other
        // cards take none: each is one purpose, one control,
        // or headed sub-sections whose headings separate.
        val source = screenSource()
        val card = source
            .substringAfter("R.string.models_language_desc")
            .substringBefore("R.string.models_advanced_section")
        assertEquals(
            1,
            Regex("AuraBlockDivider\\(").findAll(card).count(),
        )
        val pickerAt = card.indexOf("ModelsPicker.LANGUAGE")
        val lineAt = card.indexOf("AuraBlockDivider()")
        val translateAt = card.indexOf("R.string.models_translate)")
        assertTrue(pickerAt in 0 until lineAt)
        assertTrue(lineAt in 0 until translateAt)
        assertEquals(
            1,
            Regex("AuraBlockDivider\\(").findAll(source).count(),
        )
    }

    @Test
    fun installedModelsAreMonolithCardsWithTheRing() {
        // One card per installed model: glass since the approved
        // visual reference (2026-12-24) superseded the similarity
        // pass's flat step for the model family, the ring fed by
        // the card's own size label, and the old row's exact
        // controls — the selection tap, the radio that says which
        // model is active, and the delete button with its spoken
        // label.
        val card = installedCardSource()
        assertTrue(card.contains("AuraSurface("))
        assertFalse(card.contains("MonolithFlow"))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("ModelCardState.INSTALLED"))
        assertTrue(card.contains("sizeLabel = row.sizeLabel"))
        assertTrue(card.contains(".clickable(onClick = onSelect)"))
        assertTrue(card.contains("RadioButton(selected = row.active"))
        assertTrue(card.contains("R.string.models_delete"))
        // Wave 6 (§3.6): the active model's card adds the
        // affirmative hairline and the Monolith tint pair on
        // top of the arc — the current model reads by frame
        // and fill as well.
        assertTrue(card.contains("borderBrush"))
        assertTrue(card.contains("AuraDesignTokens.Monolith.ActiveTintDark"))
        assertTrue(card.contains("AuraDesignTokens.Monolith.ActiveTintLight"))
    }

    @Test
    fun theTopAppBarIsTransparentWithTheSyneHeadline() {
        // §3.6 (wave 6): the bar paints nothing of its own over
        // the canvas N0, and the title takes the Syne
        // headlineSmall register instead of the stock bar's
        // title style.
        val source = screenSource()
        assertTrue(source.contains("TopAppBarDefaults.topAppBarColors"))
        assertTrue(source.contains("containerColor = Color.Transparent"))
        assertTrue(source.contains("MaterialTheme.typography.headlineSmall"))
    }

    @Test
    fun theDownloadIsAProtagonistCard() {
        // The working card: glass since the approved visual
        // reference (2026-12-24) and protagonist by its content —
        // the ring, the title, the shipped progress sentence as
        // the card's largest type and the old area's exact cancel
        // action, now at the card's full width as the reference
        // draws it. (Its Strong-glass emphasis of the visual
        // phase was superseded by the flat register in the
        // similarity pass, 2026-12-19; the reference supersedes
        // the flat step in turn for this family.)
        val card = downloadCardSource()
        assertTrue(card.contains("AuraSurface("))
        assertFalse(card.contains("MonolithFlow"))
        assertFalse(card.contains("GlassStrength"))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("state.downloadTitle"))
        assertTrue(card.contains("state.downloadText"))
        assertTrue(card.contains("MaterialTheme.typography.headlineMedium"))
        assertTrue(card.contains("R.string.model_download_cancel"))
        // The cancel wears the kit's secondary button since
        // wave 3 (§3.6 unifies it on AuraSecondaryButton); the
        // raw OutlinedButton it replaced is gone from the card.
        assertTrue(card.contains("AuraSecondaryButton("))
        assertFalse(card.contains("OutlinedButton("))
        // §3.6's frame for the protagonist is the mint
        // hairline of §2.2 (wave 6, critic pass): the Mint
        // token's two stop lists on the card's own surface,
        // not the elevated tier's generic hairline.
        assertTrue(card.contains("borderBrush"))
        assertTrue(card.contains("AuraDesignTokens.Mint.BorderDark"))
        assertTrue(card.contains("AuraDesignTokens.Mint.BorderLight"))
    }

    @Test
    fun bothCataloguesRenderAsCardsWithStatePills() {
        // The downloads and recommendations dialogs render their
        // rows as the shared catalogue card — glass (kept: the
        // card renders inside a dialog, the floating register),
        // ring and the state pill in the three resting states —
        // and the old flat link row survives only as the ring-less
        // plain row.
        val source = screenSource()
        assertTrue(source.contains("CatalogueCard("))
        assertFalse(source.contains("private fun LinkRow"))
        val card = catalogueCardSource()
        assertTrue(card.contains("AuraSurface("))
        assertFalse(card.contains("MonolithFlow"))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("AuraChip("))
        assertTrue(card.contains("R.string.modelpack_status_installed"))
        assertTrue(card.contains("R.string.model_card_partial"))
        assertTrue(card.contains("R.string.model_card_available"))
        // §3.6's pill fills are a ternary enumeration (wave 6,
        // critic pass): partial keeps its amber container and
        // available its highest step, handed to the static chip
        // through its opt-in fill pair — whose defaults in the
        // kit keep every other seat on the binary pair.
        assertTrue(card.contains("MaterialTheme.colorScheme.tertiaryContainer"))
        assertTrue(card.contains("MaterialTheme.colorScheme.onTertiaryContainer"))
        assertTrue(card.contains("MaterialTheme.colorScheme.surfaceContainerHighest"))
        val chip = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/components/AuraChip.kt"
        )
        assertTrue(chip.contains("containerColor: Color = Color.Unspecified"))
        assertTrue(chip.contains("contentColor: Color = Color.Unspecified"))
    }

    @Test
    fun theRingPaintsNoMotionOfItsOwn() {
        // DV-4: the arc changes only when the caller's reading
        // changes. The component draws an arc and imports no
        // animation machinery at all.
        val ring = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/components/AuraProgressRing.kt"
        )
        assertTrue(ring.contains("drawArc("))
        assertFalse(ring.contains("androidx.compose.animation"))
        assertFalse(ring.contains("animate"))
    }

    @Test
    fun theRingPolicyNeverSeesASize() {
        // The written rule, pinned at the source: the policy block
        // that computes every arc fraction has no size input to
        // take — the word does not appear in it. Sizes live in the
        // presentation's label, below the policy.
        val policy = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/models/ModelCardPresentation.kt"
        )
            .substringAfter("object ModelRingPolicy")
            .substringBefore("\n}\n")
        assertFalse(policy.contains("size"))
        assertFalse(policy.contains("Size"))
        assertTrue(policy.contains("fun arcFraction(input: ModelRingInput)"))
    }

    @Test
    fun theActivityResolvesTheRingReadingsFromRealState() {
        // The pack readings come from the pack's own evaluated
        // state through the policy, and the download card's size
        // number resolves from the snapshot's catalogue key against
        // both catalogues — never from a second table.
        val activity = activitySource()
        assertTrue(activity.contains("ModelRingPolicy.packCompleteness("))
        assertTrue(activity.contains("ModelRingPolicy.packState("))
        assertTrue(activity.contains("ModelDownloadCatalog.forKey(key)?.sizeBytes"))
        assertTrue(activity.contains("LlmDownloadCatalog.forKey(key)?.sizeBytes"))
        assertTrue(activity.contains("snapshot.packTitle ?: snapshot.displayName"))
    }
}
