package com.marodriguezd.auratranscribe.trojan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The refinement journal (grill 2027-01-02): PostProcessor's
 * completions and verdicts are observed independently of the
 * package writer, then joined when a package seals. These tests
 * pin the join semantics in every order the funnels produce them:
 * a verdict noted before its completion, a verdict noted after it
 * (the local harness's real order, keyed by the delivered text —
 * the refined text when accepted, the deterministic floor when it
 * fell back), a segmented route's verdict with no whole-text
 * completion behind it, and the plain miss.
 */
class TrojanJournalTest {

    private fun completed(
        journal: TrojanJournal,
        input: String? = "determinista",
        output: String? = "refinado",
        error: String? = null,
        elapsedMs: Long = 120L,
    ) = journal.noteCompleted(
        inputText = input,
        outputText = output,
        providerId = "local-litert",
        stageKind = "local",
        error = error,
        elapsedMs = elapsedMs,
    )

    @Test
    fun verdictNotedBeforeCompletionAttachesAtCompletion() {
        val journal = TrojanJournal()
        journal.noteVerdict("refinado", "ACCEPTED")
        completed(journal)
        val taken = journal.take("determinista", "refinado")
        assertEquals("ACCEPTED", taken?.verdict)
        assertEquals("local-litert", taken?.providerId)
        assertEquals("local", taken?.stageKind)
        assertEquals(120L, taken?.elapsedMs)
        assertEquals(false, taken?.outputDiffers)
        // Consumed: a second take finds nothing.
        assertNull(journal.take("determinista", "refinado"))
    }

    @Test
    fun verdictNotedAfterCompletionIsAdoptedAtTake() {
        val journal = TrojanJournal()
        completed(journal)
        journal.noteVerdict("refinado", "ACCEPTED")
        val taken = journal.take("determinista", "refinado")
        assertEquals("ACCEPTED", taken?.verdict)
        assertEquals("local-litert", taken?.providerId)
        assertEquals(false, taken?.outputDiffers)
    }

    @Test
    fun fallbackVerdictKeyedByTheFloorJoinsTheRejectedCandidate() {
        val journal = TrojanJournal()
        completed(journal, output = "candidato rechazado")
        // The harness fell back: the delivered text is the
        // deterministic floor, and the verdict is keyed by it.
        journal.noteVerdict("determinista", "FALLBACK_DIRECTIVE")
        val taken = journal.take("determinista", "determinista")
        assertEquals("FALLBACK_DIRECTIVE", taken?.verdict)
        assertEquals("candidato rechazado", taken?.outputText)
        assertEquals(true, taken?.outputDiffers)
        val meta = TrojanRecorder.refinementMeta(
            taken, "determinista", "determinista")
        assertEquals("floored", meta["state"])
        assertEquals("FALLBACK_DIRECTIVE", meta["verdict"])
    }

    @Test
    fun segmentedRouteVerdictAloneYieldsASegmentedRecord() {
        val journal = TrojanJournal()
        journal.noteVerdict(
            "salida unida", "SEGMENTED refined=2 floored=1 segments=3")
        val taken = journal.take("entrada unida", "salida unida")
        assertEquals(
            "SEGMENTED refined=2 floored=1 segments=3", taken?.verdict)
        val meta = TrojanRecorder.refinementMeta(
            taken, "entrada unida", "salida unida")
        assertEquals("segmented", meta["state"])
    }

    @Test
    fun errorCompletionReportsErrorState() {
        val journal = TrojanJournal()
        completed(journal, output = null, error = "timeout", elapsedMs = 30_000L)
        val taken = journal.take("determinista", "determinista")
        assertEquals("timeout", taken?.error)
        val meta = TrojanRecorder.refinementMeta(
            taken, "determinista", "determinista")
        assertEquals("error", meta["state"])
    }

    @Test
    fun unobservedPairTakesNothingAndMetaSaysSo() {
        val journal = TrojanJournal()
        assertNull(journal.take("a", "b"))
        assertEquals(
            "unobserved",
            TrojanRecorder.refinementMeta(null, "antes", "después")["state"])
        assertEquals(
            "not_run",
            TrojanRecorder.refinementMeta(null, "igual", "igual")["state"])
    }

    @Test
    fun acceptedMetaCarriesProviderStageAndTiming() {
        val journal = TrojanJournal()
        completed(journal)
        journal.noteVerdict("refinado", "ACCEPTED")
        val meta = TrojanRecorder.refinementMeta(
            journal.take("determinista", "refinado"), "determinista", "refinado")
        assertEquals("accepted", meta["state"])
        assertEquals("local-litert", meta["provider"])
        assertEquals("local", meta["stage"])
        assertEquals(120L, meta["elapsed_ms"])
    }

    @Test
    fun inputOnlyMatchFlagsTheOutputDifference() {
        val journal = TrojanJournal()
        completed(journal)
        // Snippet expansion rewrote the delivered text on the way
        // to the field: the take falls back to the input match.
        val taken = journal.take("determinista", "refinado expandido")
        assertEquals("refinado", taken?.outputText)
        assertTrue(taken?.outputDiffers == true)
    }

    @Test
    fun sameTextDictatedTwiceTakesOneObservationEach() {
        val journal = TrojanJournal()
        completed(journal, elapsedMs = 100L)
        completed(journal, elapsedMs = 200L)
        assertEquals(200L, journal.take("determinista", "refinado")?.elapsedMs)
        assertEquals(100L, journal.take("determinista", "refinado")?.elapsedMs)
        assertNull(journal.take("determinista", "refinado"))
    }
}
