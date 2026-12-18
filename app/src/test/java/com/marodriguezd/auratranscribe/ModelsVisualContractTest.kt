package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V4 Modelos (DV-6.6 · P1
 * «Tarjetas con peso»), in the [RepoSource] pattern of the earlier
 * visual pieces: the properties no JVM seam can exercise — the
 * glass cards, the ring on every card family, the protagonist
 * download card, the policy's blindness to size — are pinned
 * against the sources. The runtime-testable half of the rule has
 * its own suite (`ModelRingPolicyTest`).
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
    fun theSectionCardsAreTintedGlass() {
        // DV-1: the surface's furniture is the kit glass — the old
        // flat AuraCard containers are gone from this screen.
        val source = screenSource()
        assertTrue(source.contains("AuraGlassSurface("))
        assertFalse(source.contains("AuraCard("))
    }

    @Test
    fun installedModelsAreGlassCardsWithTheRing() {
        // One card per installed model: glass, the ring fed by the
        // card's own size label, and the old row's exact controls —
        // the selection tap, the radio that says which model is
        // active, and the delete button with its spoken label.
        val card = installedCardSource()
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("ModelCardState.INSTALLED"))
        assertTrue(card.contains("sizeLabel = row.sizeLabel"))
        assertTrue(card.contains(".clickable(onClick = onSelect)"))
        assertTrue(card.contains("RadioButton(selected = row.active"))
        assertTrue(card.contains("R.string.models_delete"))
    }

    @Test
    fun theDownloadIsAProtagonistCard() {
        // The working card: strong glass, the ring, the title, the
        // shipped progress sentence as the card's largest type and
        // the old area's exact cancel action.
        val card = downloadCardSource()
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("GlassStrength.Strong"))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("state.downloadTitle"))
        assertTrue(card.contains("state.downloadText"))
        assertTrue(card.contains("MaterialTheme.typography.headlineMedium"))
        assertTrue(card.contains("R.string.model_download_cancel"))
    }

    @Test
    fun bothCataloguesRenderAsCardsWithStatePills() {
        // The downloads and recommendations dialogs render their
        // rows as the shared catalogue card — glass, ring and the
        // state pill in the three resting states — and the old flat
        // link row survives only as the ring-less plain row.
        val source = screenSource()
        assertTrue(source.contains("CatalogueCard("))
        assertFalse(source.contains("private fun LinkRow"))
        val card = catalogueCardSource()
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("ModelRingBadge("))
        assertTrue(card.contains("AuraChip("))
        assertTrue(card.contains("R.string.modelpack_status_installed"))
        assertTrue(card.contains("R.string.model_card_partial"))
        assertTrue(card.contains("R.string.model_card_available"))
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
            .substringBefore("data class ModelCardPresentation")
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
