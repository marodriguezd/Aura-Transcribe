package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pieza 5 of the live-subtitle line (design MOD, critique H3/L3):
 * the start gate's state table and its offers. The gate judges the
 * Nemotron's presence by the house rule — the catalog file with the
 * catalog's exact size — so a partial download or a same-name file
 * of any other size reads as missing, never as installed; and an
 * installed-but-inactive Nemotron is its own state, split by
 * whether an active model exists to run batch subtitles on.
 */
class SubtitleModelGateTest {

    private val entries = ModelDownloadCatalog.entries()
    private val nemotron = ModelDownloadCatalog.forKey(ModelLanguageGrades.NEMOTRON)!!
    private val cohere = ModelDownloadCatalog.forKey(ModelLanguageGrades.COHERE)!!

    private fun evaluate(
        installed: Map<String, Long>,
        active: String?,
    ): SubtitleModelGate.State = SubtitleModelGate.evaluate(entries, installed, active)

    @Test
    fun nemotronInstalledAndActiveIsReady() {
        val state = evaluate(
            mapOf(nemotron.fileName to nemotron.sizeBytes),
            nemotron.fileName,
        )
        assertEquals(SubtitleModelGate.State.READY, state)
        assertEquals(
            listOf(SubtitleModelGate.Offer.START_NOW),
            SubtitleModelGate.offers(state),
        )
    }

    @Test
    fun emptyDirectoryAndNoMarkerIsNoModel() {
        assertEquals(
            SubtitleModelGate.State.NO_MODEL,
            evaluate(emptyMap(), null),
        )
        assertEquals(
            SubtitleModelGate.State.NO_MODEL,
            evaluate(emptyMap(), ""),
        )
        // A null listing reads as an empty directory.
        assertEquals(
            SubtitleModelGate.State.NO_MODEL,
            SubtitleModelGate.evaluate(entries, null, null),
        )
    }

    @Test
    fun anotherModelActiveAndNoNemotronIsNemotronMissing() {
        val state = evaluate(
            mapOf(cohere.fileName to cohere.sizeBytes),
            cohere.fileName,
        )
        assertEquals(SubtitleModelGate.State.NEMOTRON_MISSING, state)
        assertEquals(
            listOf(
                SubtitleModelGate.Offer.DOWNLOAD_AND_ACTIVATE,
                SubtitleModelGate.Offer.DOWNLOAD_ONLY,
            ),
            SubtitleModelGate.offers(state),
        )
    }

    @Test
    fun anotherModelInstalledButNothingActiveIsStillNemotronMissing() {
        // The download offers do not depend on the other model being
        // the active one: what is missing is the Nemotron.
        assertEquals(
            SubtitleModelGate.State.NEMOTRON_MISSING,
            evaluate(mapOf(cohere.fileName to cohere.sizeBytes), null),
        )
    }

    @Test
    fun nemotronPresentButNotActiveOffersActivationAndBatch() {
        // The regression this state exists to pin (critique H3): a
        // present-but-inactive Nemotron must surface the activation
        // offer — with the batch continuation as the no-touch option —
        // never a silent start on the other model.
        val state = evaluate(
            mapOf(
                nemotron.fileName to nemotron.sizeBytes,
                cohere.fileName to cohere.sizeBytes,
            ),
            cohere.fileName,
        )
        assertEquals(SubtitleModelGate.State.NEMOTRON_INACTIVE_WITH_BATCH, state)
        assertEquals(
            listOf(
                SubtitleModelGate.Offer.ACTIVATE,
                SubtitleModelGate.Offer.CONTINUE_IN_BATCH,
            ),
            SubtitleModelGate.offers(state),
        )
    }

    @Test
    fun nemotronPresentWithNothingActiveOffersActivationOnly() {
        // No active model means no batch regime exists to continue
        // on: activation is the only way out that is not a dead end.
        val state = evaluate(
            mapOf(nemotron.fileName to nemotron.sizeBytes),
            null,
        )
        assertEquals(SubtitleModelGate.State.NEMOTRON_INACTIVE_NO_BATCH, state)
        assertEquals(
            listOf(SubtitleModelGate.Offer.ACTIVATE),
            SubtitleModelGate.offers(state),
        )
    }

    @Test
    fun partialNemotronFileDoesNotCountAsPresent() {
        // The L3 rule: one byte short of the catalog size is a
        // partial download, not an installed model — even when the
        // marker names it, the gate treats it as missing and the
        // flow offers the download that repairs it.
        val partial = mapOf(nemotron.fileName to nemotron.sizeBytes - 1)
        assertEquals(
            SubtitleModelGate.State.NO_MODEL,
            evaluate(partial, nemotron.fileName),
        )
        assertEquals(
            SubtitleModelGate.State.NEMOTRON_MISSING,
            evaluate(
                partial + (cohere.fileName to cohere.sizeBytes),
                cohere.fileName,
            ),
        )
    }

    @Test
    fun oversizedSameNameFileDoesNotCountAsPresentEither() {
        val foreign = mapOf(nemotron.fileName to nemotron.sizeBytes + 1)
        assertEquals(
            SubtitleModelGate.State.NO_MODEL,
            evaluate(foreign, nemotron.fileName),
        )
    }

    @Test
    fun activeMarkerNamingAMissingFileCountsAsNoActiveModel() {
        // A dangling marker (the file was deleted behind the app's
        // back) must not conjure a batch fallback out of nothing.
        val state = evaluate(
            mapOf(nemotron.fileName to nemotron.sizeBytes),
            cohere.fileName,
        )
        assertEquals(SubtitleModelGate.State.NEMOTRON_INACTIVE_NO_BATCH, state)
    }

    @Test
    fun importedActiveModelCountsAsABatchFallback() {
        // A hand-imported model is in no catalog, but the marker
        // names it and the file is there: the engine can load it, so
        // it is both "a model" for the missing state and the batch
        // fallback for the inactive state.
        val imported = "my-imported-model.gguf"
        assertEquals(
            SubtitleModelGate.State.NEMOTRON_MISSING,
            evaluate(mapOf(imported to 123_456L), imported),
        )
        assertEquals(
            SubtitleModelGate.State.NEMOTRON_INACTIVE_WITH_BATCH,
            evaluate(
                mapOf(
                    imported to 123_456L,
                    nemotron.fileName to nemotron.sizeBytes,
                ),
                imported,
            ),
        )
    }
}
