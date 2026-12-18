package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryWordCard
import com.marodriguezd.auratranscribe.ui.dictionary.DictionaryWordPresentation
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The correction card's reading of a stored line (visual phase,
 * DV-6.2 · C1): the card splits a line exactly where the pipeline
 * does — [CorrectionLearner.parsePair], the corrector's own
 * reading — and invents nothing for the lines that are not pairs.
 * Display only: the stored line is never rewritten.
 */
class DictionaryWordPresentationTest {

    @Test
    fun aPairLineSplitsIntoItsTwoForms() {
        assertEquals(
            DictionaryWordCard.Pair("madriz", "Madrid"),
            DictionaryWordPresentation.cardFor("madriz => Madrid"),
        )
    }

    @Test
    fun aPairLineTrimsBothSides() {
        assertEquals(
            DictionaryWordCard.Pair("korda", "Korda"),
            DictionaryWordPresentation.cardFor("  korda  =>  Korda "),
        )
    }

    @Test
    fun aMultiWordPairKeepsBothSidesWhole() {
        assertEquals(
            DictionaryWordCard.Pair("san sebastian", "San Sebastián"),
            DictionaryWordPresentation.cardFor("san sebastian => San Sebastián"),
        )
    }

    @Test
    fun aPlainWordIsASingleForm() {
        // A word the editor accepted and the terms migration has
        // not claimed yet: shown as it is, no arrow invented.
        assertEquals(
            DictionaryWordCard.Single("Korda"),
            DictionaryWordPresentation.cardFor("Korda"),
        )
    }

    @Test
    fun aDanglingArrowIsASingleForm() {
        // The save path refuses these, but a hand-edited file can
        // hold one; the card must not present half a pair.
        assertEquals(
            DictionaryWordCard.Single("madriz =>"),
            DictionaryWordPresentation.cardFor("madriz =>"),
        )
        assertEquals(
            DictionaryWordCard.Single("=> Madrid"),
            DictionaryWordPresentation.cardFor("=> Madrid"),
        )
    }

    @Test
    fun aCommentLineIsASingleForm() {
        assertEquals(
            DictionaryWordCard.Single("# notas"),
            DictionaryWordPresentation.cardFor("# notas"),
        )
    }
}
