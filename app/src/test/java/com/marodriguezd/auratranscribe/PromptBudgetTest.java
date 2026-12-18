package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure tests for the prompt editor's budget meter ({@link
 * PromptBudget}): the meter must speak the write path's own
 * numbers, so every expectation here is one of the values {@code
 * NeuroSymbolicHarnessTest} pins for the harness itself — the
 * meter can never drift from the bound {@code PromptProfiles.write}
 * enforces, because both read the same computation.
 */
public class PromptBudgetTest {

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }

    @Test
    public void theCapIsTheWritePathsBound() {
        assertEquals(NeuroSymbolicHarness.MAX_WORST_CASE_PROMPT_TOKENS,
                PromptBudget.CAP_TOKENS);
        assertEquals(3576, PromptBudget.CAP_TOKENS);
    }

    @Test
    public void anEmptyBodyAlreadySpendsTheFixedAssemblyShare() {
        // The system prompt and a whole dictation budget ride on
        // every assembled prompt: the meter starts at 1,045 of
        // 3,576, calm — never at a made-up zero.
        assertEquals(1045, PromptBudget.worstCaseTokens(null));
        assertEquals(1045, PromptBudget.worstCaseTokens(""));
        assertEquals(1045.0 / 3576.0, PromptBudget.fraction(""), 1e-9);
        assertEquals(PromptBudget.Band.CALM, PromptBudget.band(""));
        assertTrue(PromptBudget.fits(""));
    }

    @Test
    public void aPlainInstructionStaysCalm() {
        assertEquals(1057, PromptBudget.worstCaseTokens("Rewrite the transcript."));
        assertEquals(PromptBudget.Band.CALM,
                PromptBudget.band("Rewrite the transcript."));
        assertTrue(PromptBudget.fits("Rewrite the transcript."));
    }

    @Test
    public void aPlaceholderBodyIsChargedForTheDictationItCarries() {
        // 9 characters of body, 2,098 worst-case tokens: the
        // dictation the placeholder injects is what spends the
        // budget — the honest reason a character count would lie.
        assertEquals(2098, PromptBudget.worstCaseTokens("${output}"));
        assertEquals(2098.0 / 3576.0, PromptBudget.fraction("${output}"), 1e-9);
        assertEquals(PromptBudget.Band.CALM, PromptBudget.band("${output}"));
        assertTrue(PromptBudget.fits("${output}"));
    }

    @Test
    public void theLargestStorableBodySitsAtTheCapAndWarms() {
        // 5,062 plain alphabetic characters fit exactly (the D3
        // boundary): full bar, warm band, still storable.
        String body = repeat('a', 5062);
        assertEquals(3576, PromptBudget.worstCaseTokens(body));
        assertEquals(1.0, PromptBudget.fraction(body), 1e-9);
        assertEquals(PromptBudget.Band.WARM, PromptBudget.band(body));
        assertTrue(PromptBudget.fits(body));
    }

    @Test
    public void aLongPlainBodyWarmsBeforeTheCap() {
        String body = repeat('a', 4500);
        assertEquals(PromptBudget.Band.WARM, PromptBudget.band(body));
        assertTrue(PromptBudget.fits(body));
    }

    @Test
    public void theWitnessBodyIsOverAndTheBarClamps() {
        // The D3 first-pass witness: 5,300 alphabetic characters
        // measure 3,695 against the 3,576 cap — over, unstorable,
        // and the bar clamps at full instead of overflowing.
        String body = repeat('a', 5300);
        assertEquals(3695, PromptBudget.worstCaseTokens(body));
        assertEquals(1.0, PromptBudget.fraction(body), 1e-9);
        assertEquals(PromptBudget.Band.OVER, PromptBudget.band(body));
        assertFalse(PromptBudget.fits(body));
    }
}
