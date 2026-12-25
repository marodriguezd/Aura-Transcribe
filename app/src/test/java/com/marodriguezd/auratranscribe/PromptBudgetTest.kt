package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure tests for the prompt editor's budget meter ([PromptBudget]):
 * the meter must speak the write path's own numbers, so every
 * expectation here is one of the values `NeuroSymbolicHarnessTest`
 * pins for the harness itself — the meter can never drift from the
 * bound `PromptProfiles.write` enforces, because both read the
 * same computation.
 */
class PromptBudgetTest {

    private fun repeat(c: Char, count: Int): String = c.toString().repeat(count)

    @Test
    fun theCapIsTheWritePathsBound() {
        assertEquals(
            NeuroSymbolicHarness.MAX_WORST_CASE_PROMPT_TOKENS.toLong(),
            PromptBudget.CAP_TOKENS.toLong(),
        )
        assertEquals(3576L, PromptBudget.CAP_TOKENS.toLong())
    }

    @Test
    fun anEmptyBodyAlreadySpendsTheFixedAssemblyShare() {
        // The system prompt and a whole dictation budget ride on
        // every assembled prompt: the meter starts at 1,045 of
        // 3,576, calm — never at a made-up zero.
        assertEquals(1045L, PromptBudget.worstCaseTokens(null).toLong())
        assertEquals(1045L, PromptBudget.worstCaseTokens("").toLong())
        assertEquals(1045.0 / 3576.0, PromptBudget.fraction(""), 1e-9)
        assertEquals(PromptBudget.Band.CALM, PromptBudget.band(""))
        assertTrue(PromptBudget.worstCaseTokens("") <= PromptBudget.CAP_TOKENS)
    }

    @Test
    fun aPlainInstructionStaysCalm() {
        assertEquals(1057L, PromptBudget.worstCaseTokens("Rewrite the transcript.").toLong())
        assertEquals(
            PromptBudget.Band.CALM,
            PromptBudget.band("Rewrite the transcript."),
        )
        assertTrue(
            PromptBudget.worstCaseTokens("Rewrite the transcript.") <=
                PromptBudget.CAP_TOKENS
        )
    }

    @Test
    fun aPlaceholderBodyIsChargedForTheDictationItCarries() {
        // 9 characters of body, 2,098 worst-case tokens: the
        // dictation the placeholder injects is what spends the
        // budget — the honest reason a character count would lie.
        assertEquals(2098L, PromptBudget.worstCaseTokens("\${output}").toLong())
        assertEquals(2098.0 / 3576.0, PromptBudget.fraction("\${output}"), 1e-9)
        assertEquals(PromptBudget.Band.CALM, PromptBudget.band("\${output}"))
        assertTrue(PromptBudget.worstCaseTokens("\${output}") <= PromptBudget.CAP_TOKENS)
    }

    @Test
    fun theLargestStorableBodySitsAtTheCapAndWarms() {
        // 5,062 plain alphabetic characters fit exactly (the D3
        // boundary): full bar, warm band, still storable.
        val body = repeat('a', 5062)
        assertEquals(3576L, PromptBudget.worstCaseTokens(body).toLong())
        assertEquals(1.0, PromptBudget.fraction(body), 1e-9)
        assertEquals(PromptBudget.Band.WARM, PromptBudget.band(body))
        assertTrue(PromptBudget.worstCaseTokens(body) <= PromptBudget.CAP_TOKENS)
    }

    @Test
    fun aLongPlainBodyWarmsBeforeTheCap() {
        val body = repeat('a', 4500)
        assertEquals(PromptBudget.Band.WARM, PromptBudget.band(body))
        assertTrue(PromptBudget.worstCaseTokens(body) <= PromptBudget.CAP_TOKENS)
    }

    @Test
    fun theWitnessBodyIsOverAndTheBarClamps() {
        // The D3 first-pass witness: 5,300 alphabetic characters
        // measure 3,695 against the 3,576 cap — over, unstorable,
        // and the bar clamps at full instead of overflowing.
        val body = repeat('a', 5300)
        assertEquals(3695L, PromptBudget.worstCaseTokens(body).toLong())
        assertEquals(1.0, PromptBudget.fraction(body), 1e-9)
        assertEquals(PromptBudget.Band.OVER, PromptBudget.band(body))
        assertTrue(PromptBudget.worstCaseTokens(body) > PromptBudget.CAP_TOKENS)
    }
}
