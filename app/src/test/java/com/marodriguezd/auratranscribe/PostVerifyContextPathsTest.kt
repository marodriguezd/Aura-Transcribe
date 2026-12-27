package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * postVerify paths the clip1 battery does not reach because it always
 * passes DictationContext.EMPTY: the cursor-continuation alignment and
 * the protected-token casing restore, plus the blank-line paragraph
 * layout the localised prompt's own worked example teaches the model.
 * A faithful long output must survive all of them unchanged.
 */
class PostVerifyContextPathsTest {

    @Test
    fun clip1WithMidSentenceCursorContextIsAcceptedAndAligned() {
        val ctx = DictationContext.of(
            "com.example.app", "y entonces le dije que ", null
        )
        val p = NeuroSymbolicHarness.preProcess(CLIP1, ctx, false)
        val res = NeuroSymbolicHarness.postVerify(CLIP1_PUNCTUATED, p, ctx, false)
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict())
        // Mid-sentence continuation: the capital is aligned down, the
        // rest of the faithful text is delivered untouched.
        assertTrue(res.finalText().startsWith("cuanto sobre mi frente"))
        assertEquals(CLIP1_PUNCTUATED.length, res.finalText().length)
    }

    @Test
    fun clip1WithSentenceBoundaryContextIsAcceptedVerbatim() {
        val ctx = DictationContext.of(
            "com.example.app", "Ya terminé la frase anterior. ", null
        )
        val p = NeuroSymbolicHarness.preProcess(CLIP1, ctx, false)
        val res = NeuroSymbolicHarness.postVerify(CLIP1_PUNCTUATED, p, ctx, false)
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict())
        assertEquals(CLIP1_PUNCTUATED, res.finalText())
    }

    @Test
    fun clip1FaithfulBlankLineParagraphsAreAccepted() {
        val paragraphs =
            "Cuanto sobre mi frente y solas nubes brillando\n" +
                "un punto al sol, entre mis sueños desfilaron\n" +
                "como aves peregrinas, de su canto al compás\n" +
                "llevando el vuelo.\n\n" +
                "Y al querer enjaularlas yo en palabras del olvido,\n" +
                "a los montes se me fueron, por cada uno\n" +
                "de estos pobres cantos, hijos del alma,\n" +
                "que con ella os dejo, cuantos en el primer bajido endeble."
        val p = NeuroSymbolicHarness.preProcess(CLIP1, DictationContext.EMPTY, false)
        val res = NeuroSymbolicHarness.postVerify(paragraphs, p, DictationContext.EMPTY, false)
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict())
        assertEquals(paragraphs, res.finalText())
    }

    @Test
    fun protectedTokenCasingRestoreRunsWithoutThrowing() {
        val input = "el comando git_push falló dos veces y no se repitió el error " +
            "en toda la mañana de trabajo"
        val p = NeuroSymbolicHarness.preProcess(input, DictationContext.EMPTY, false)
        assertTrue(p.invariants.protectedTokens.contains("git_push"))
        val res = NeuroSymbolicHarness.postVerify(
            "El comando Git_push falló dos veces y no se repitió el error " +
                "en toda la mañana de trabajo.",
            p, DictationContext.EMPTY, false
        )
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict())
        // The casing restore runs with a non-empty token list: the
        // model's capitalised token is restored to the dictated casing.
        assertTrue(res.finalText().contains(" git_push "))
    }

    companion object {
        private const val CLIP1 =
            "Cuanto sobre mi frente y solas nubes brillando un punto al sol entre mis " +
                "sueños desfilaron como aves peregrinas de su canto al compás llevando " +
                "el vuelo y al querer enjaularlas yo en palabras del olvido a los montes " +
                "se me fueron por cada uno de estos pobres cantos hijos del alma que con " +
                "ella os dejo cuantos en el primer bajido endeble"

        private const val CLIP1_PUNCTUATED =
            "Cuanto sobre mi frente y solas nubes brillando, un punto al sol, entre mis " +
                "sueños desfilaron como aves peregrinas, de su canto al compás llevando " +
                "el vuelo, y al querer enjaularlas yo en palabras del olvido, a los montes " +
                "se me fueron, por cada uno de estos pobres cantos, hijos del alma, que " +
                "con ella os dejo, cuantos en el primer bajido endeble."
    }
}
