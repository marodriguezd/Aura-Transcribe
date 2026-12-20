package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The few-shot TEST fixtures (src/test/resources/fewshot/, with
 * their README's provenance and boundary: test material, never
 * production corpus). Two checks per language: the post-LLM guard
 * accepts each register's expected output against the raw input —
 * no false positive per language — and a doctored digit swap in
 * the Formal fragment trips the guard, proving it sees the
 * numbers in that language at all.
 */
class FewShotFixturesTest {

    private data class Fixture(val register: String, val input: String, val expected: String)

    private fun fixtures(language: String): List<Fixture> {
        val stream = javaClass.getResourceAsStream("/fewshot/$language.txt")
        assertTrue("missing fewshot fixture file for $language", stream != null)
        val text = stream!!.bufferedReader(Charsets.UTF_8).readText()
        return text.split("\n---\n").map { block ->
            val fields = block.lines().filter { it.isNotBlank() }.associate { line ->
                val key = line.substringBefore(": ")
                key to line.substringAfter(": ")
            }
            Fixture(
                register = fields.getValue("register"),
                input = fields.getValue("input"),
                expected = fields.getValue("expected"),
            )
        }
    }

    private fun verdict(input: String, candidate: String): NeuroSymbolicHarness.Verdict {
        val pre = NeuroSymbolicHarness.preProcess(input, DictationContext.EMPTY, false)
        return NeuroSymbolicHarness.postVerify(
            candidate, pre, DictationContext.EMPTY, false,
        ).verdict()
    }

    @Test
    fun everyLanguageHasTheThreeRegisters() {
        for (language in LANGUAGES) {
            val registers = fixtures(language).map { it.register }
            assertEquals(
                "$language registers",
                listOf("formal", "casual", "very_casual"),
                registers,
            )
        }
    }

    @Test
    fun theGuardAcceptsEveryExpectedRegisterOutput() {
        for (language in LANGUAGES) {
            for (fixture in fixtures(language)) {
                assertEquals(
                    "$language/${fixture.register} must not trip the guard",
                    NeuroSymbolicHarness.Verdict.ACCEPTED,
                    verdict(fixture.input, fixture.expected),
                )
            }
        }
    }

    @Test
    fun theGuardSeesTheNumbersInEveryLanguage() {
        for (language in LANGUAGES) {
            val formal = fixtures(language).first { it.register == "formal" }
            assertTrue(
                "$language formal fixture must carry the 241 probe",
                formal.input.contains("241") && formal.expected.contains("241"),
            )
            val doctored = formal.expected.replace("241", "242")
            val measured = verdict(formal.input, doctored)
            if (language in DIGIT_GUARD_LANGUAGES) {
                assertNotEquals(
                    "$language digit swap must trip the guard",
                    NeuroSymbolicHarness.Verdict.ACCEPTED,
                    measured,
                )
            } else {
                // Measured limitation, pinned on purpose (see the
                // fixtures README): the guard's number pattern does
                // not see digits glued inside CJK text, so a swap
                // there is currently invisible to it.
                assertEquals(
                    "$language digit swap is currently invisible to the guard",
                    NeuroSymbolicHarness.Verdict.ACCEPTED,
                    measured,
                )
            }
        }
    }

    private companion object {
        val LANGUAGES = listOf("en", "de", "fr", "it", "zh")

        /** Languages whose digit tokens the guard's number
         *  invariant engages with (space/punctuation-delimited
         *  digits). Chinese is measured out: its digits arrive
         *  glued between han characters, which the pattern's
         *  letter lookbehind excludes. */
        val DIGIT_GUARD_LANGUAGES = setOf("en", "de", "fr", "it")
    }
}
