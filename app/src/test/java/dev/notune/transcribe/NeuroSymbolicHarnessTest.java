package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM unit tests for {@link NeuroSymbolicHarness}: stutter collapse,
 * chatter/fence/quote sanitization, repetition-loop rejection, length-ratio
 * guard, number & negation preservation, protected technical casing restoration,
 * URL/email preservation, cursor-continuation alignment, and Voice Edit Mode.
 */
public class NeuroSymbolicHarnessTest {

    @Test
    public void preProcessCollapsesAdjacentStuttersWhileKeepingNumbers() {
        NeuroSymbolicHarness.PreResult es = NeuroSymbolicHarness.preProcess(
                "  el   el archivo  de  10 10 megas  ", DictationContext.EMPTY, false);
        assertEquals("el archivo de 10 10 megas", es.cleanedText);
        assertEquals("el archivo de 10 10 megas", es.deterministicFallbackText);

        NeuroSymbolicHarness.PreResult en = NeuroSymbolicHarness.preProcess(
                "The the the script works", DictationContext.EMPTY, false);
        assertEquals("The script works", en.cleanedText);
    }

    @Test
    public void postVerifyStripsChatterPreamblesFencesAndSpuriousQuotes() {
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "hola mundo esto es una prueba", DictationContext.EMPTY, false);

        // English preamble + think block + fences + spurious quotes
        NeuroSymbolicHarness.VerificationResult en = NeuroSymbolicHarness.postVerify(
                "<think>reasoning</think>\n```\nHere is the corrected text: \"Hola mundo, esto es una prueba.\"\n```",
                pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, en.verdict());
        assertEquals("Hola mundo, esto es una prueba.", en.finalText());

        // Spanish preamble + guillemets
        NeuroSymbolicHarness.VerificationResult es = NeuroSymbolicHarness.postVerify(
                "Aquí tienes el texto corregido:\n«Hola mundo, esto es una prueba.»",
                pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, es.verdict());
        assertEquals("Hola mundo, esto es una prueba.", es.finalText());

        // Preserve quotes when input was originally quoted
        NeuroSymbolicHarness.PreResult quotedPre = NeuroSymbolicHarness.preProcess(
                "\"hola mundo\"", DictationContext.EMPTY, false);
        NeuroSymbolicHarness.VerificationResult quoted = NeuroSymbolicHarness.postVerify(
                "\"Hola mundo.\"", quotedPre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, quoted.verdict());
        assertEquals("\"Hola mundo.\"", quoted.finalText());

        // toString() must never leak user text
        assertFalse(en.toString().contains("Hola mundo"));
        assertFalse(pre.toString().contains("hola mundo"));
    }

    @Test
    public void repetitionLoopGuardRejectsLoopsInBothDictationAndVoiceEditModes() {
        String loop = "we need to check the build logs check the build logs check the build logs";

        NeuroSymbolicHarness.PreResult dictPre = NeuroSymbolicHarness.preProcess(
                "we need to check the build logs right now", DictationContext.EMPTY, false);
        NeuroSymbolicHarness.VerificationResult dictRes = NeuroSymbolicHarness.postVerify(
                loop, dictPre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP, dictRes.verdict());
        assertEquals(dictPre.deterministicFallbackText, dictRes.finalText());

        NeuroSymbolicHarness.PreResult editPre = NeuroSymbolicHarness.preProcess(
                "make this shorter", DictationContext.of("com.notes", "", "Check the build logs."), true);
        NeuroSymbolicHarness.VerificationResult editRes = NeuroSymbolicHarness.postVerify(
                loop, editPre, DictationContext.of("com.notes", "", "Check the build logs."), true);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP, editRes.verdict());
        assertEquals(editPre.deterministicFallbackText, editRes.finalText());
    }

    @Test
    public void lengthRatioGuardRejectsHallucinatedExplosionsAndTruncations() {
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "please send the quarterly report before friday afternoon",
                DictationContext.EMPTY, false);

        // Hallucinated explosion
        String exploded = "Please send the quarterly report before Friday afternoon. "
                + "Also remember to attach every single spreadsheet, chart, appendix, "
                + "executive summary, and follow-up meeting agenda for the entire board.";
        NeuroSymbolicHarness.VerificationResult tooLong = NeuroSymbolicHarness.postVerify(
                exploded, pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, tooLong.verdict());
        assertEquals(pre.deterministicFallbackText, tooLong.finalText());

        // Catastrophic truncation
        NeuroSymbolicHarness.VerificationResult tooShort = NeuroSymbolicHarness.postVerify(
                "Send it.", pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, tooShort.verdict());
        assertEquals(pre.deterministicFallbackText, tooShort.finalText());
    }

    @Test
    public void numberPreservationAllowsFormattingChangesButRejectsCorruptedDigits() {
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "el presupuesto de 2026 es de 10000 euros", DictationContext.EMPTY, false);

        // 10000 -> 10.000 keeps identical digit skeleton "10000" -> ACCEPTED
        NeuroSymbolicHarness.VerificationResult formatted = NeuroSymbolicHarness.postVerify(
                "El presupuesto de 2026 es de 10.000 euros.", pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, formatted.verdict());
        assertEquals("El presupuesto de 2026 es de 10.000 euros.", formatted.finalText());

        // 2026 -> 2024 corrupts digits -> FALLBACK_NUMBERS
        NeuroSymbolicHarness.VerificationResult corrupted = NeuroSymbolicHarness.postVerify(
                "El presupuesto de 2024 es de 10.000 euros.", pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, corrupted.verdict());
        assertEquals(pre.deterministicFallbackText, corrupted.finalText());

        // Dropped number -> FALLBACK_NUMBERS
        NeuroSymbolicHarness.VerificationResult dropped = NeuroSymbolicHarness.postVerify(
                "El presupuesto de 2026 es de muchos euros.", pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, dropped.verdict());
    }

    @Test
    public void negationGuardRejectsDroppedSpanishAndEnglishNegations() {
        NeuroSymbolicHarness.PreResult esPre = NeuroSymbolicHarness.preProcess(
                "no quiero desplegar hoy", DictationContext.EMPTY, false);
        NeuroSymbolicHarness.VerificationResult esDropped = NeuroSymbolicHarness.postVerify(
                "Quiero desplegar hoy.", esPre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_NEGATION, esDropped.verdict());
        assertEquals(esPre.deterministicFallbackText, esDropped.finalText());

        NeuroSymbolicHarness.PreResult enPre = NeuroSymbolicHarness.preProcess(
                "do not merge this branch yet", DictationContext.EMPTY, false);
        NeuroSymbolicHarness.VerificationResult enDropped = NeuroSymbolicHarness.postVerify(
                "Merge this branch yet.", enPre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_NEGATION, enDropped.verdict());

        // Contraction preserving negation passes
        NeuroSymbolicHarness.VerificationResult enKept = NeuroSymbolicHarness.postVerify(
                "Don't merge this branch yet.", enPre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, enKept.verdict());
        assertEquals("Don't merge this branch yet.", enKept.finalText());
    }

    @Test
    public void restoresProtectedTokenCasingAndEnforcesUrlEmailPreservation() {
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "run PostProcessor with camelCase snake_case Q4_K_M --force and check https://example.com/docs or dev@example.com",
                DictationContext.EMPTY, false);

        // LLM mangled casing of technical tokens -> deterministically restored
        NeuroSymbolicHarness.VerificationResult repaired = NeuroSymbolicHarness.postVerify(
                "Run postprocessor with camelcase SNAKE_CASE q4_k_m --FORCE and check https://example.com/docs or dev@example.com.",
                pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, repaired.verdict());
        assertEquals(
                "Run PostProcessor with camelCase snake_case Q4_K_M --force and check https://example.com/docs or dev@example.com.",
                repaired.finalText());

        // Dropped URL -> FALLBACK_URL_EMAIL
        NeuroSymbolicHarness.VerificationResult missingUrl = NeuroSymbolicHarness.postVerify(
                "Run PostProcessor with camelCase snake_case Q4_K_M --force and check the docs or dev@example.com.",
                pre, DictationContext.EMPTY, false);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_URL_EMAIL, missingUrl.verdict());
    }

    @Test
    public void cursorContinuationAlignmentLowercasesMidSentenceButRespectsBoundariesAndAcronyms() {
        DictationContext midSentence = DictationContext.of(
                "com.notes", "Mañana revisamos el ", "");
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "script de despliegue", midSentence, false);
        NeuroSymbolicHarness.VerificationResult aligned = NeuroSymbolicHarness.postVerify(
                "Script de despliegue.", pre, midSentence, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, aligned.verdict());
        assertEquals("script de despliegue.", aligned.finalText());

        // Sentence boundaries keep capitalization
        for (String boundary : new String[]{"Hola. ", "Listo! ", "Seguro? ", ""}) {
            DictationContext ctx = DictationContext.of("com.notes", boundary, "");
            NeuroSymbolicHarness.VerificationResult res = NeuroSymbolicHarness.postVerify(
                    "Script de despliegue.", pre, ctx, false);
            assertEquals("Script de despliegue.", res.finalText());
        }

        // Pronoun "I" and acronyms like "JNI" stay uppercase even mid-sentence
        NeuroSymbolicHarness.PreResult pronounPre = NeuroSymbolicHarness.preProcess(
                "I will check it", midSentence, false);
        assertEquals("I will check it.",
                NeuroSymbolicHarness.postVerify("I will check it.", pronounPre, midSentence, false)
                        .finalText());

        NeuroSymbolicHarness.PreResult acronymPre = NeuroSymbolicHarness.preProcess(
                "JNI bridge works", midSentence, false);
        assertEquals("JNI bridge works.",
                NeuroSymbolicHarness.postVerify("JNI bridge works.", acronymPre, midSentence, false)
                        .finalText());
    }

    @Test
    public void voiceEditModeBypassesDictationFaithfulnessButStillSanitizes() {
        DictationContext ctx = DictationContext.of(
                "com.notes", "", "No quiero desplegar la versión 2026 todavía.");
        NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                "translate to English and make it very short", ctx, true);

        // Short translated output has no "no" or "2026" and is shorter -> ACCEPTED in Voice Edit Mode
        NeuroSymbolicHarness.VerificationResult res = NeuroSymbolicHarness.postVerify(
                "Result: \"Hold the release.\"", pre, ctx, true);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals("Hold the release.", res.finalText());
    }

    @Test
    public void buildLocalPromptCapsTextBeforeTo160CharsAndUsesCompactDefaultPrompt() {
        StringBuilder longBefore = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longBefore.append('a');
        }
        longBefore.append("TAIL_MARKER");
        DictationContext ctx = DictationContext.of("com.notes", longBefore.toString(), "");

        NeuroSymbolicHarness.LocalPrompt compact = NeuroSymbolicHarness.buildLocalPrompt(
                "ignored built-in", true, "hola mundo", ctx, false);
        assertTrue(compact.systemPrompt.contains(NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT));
        assertTrue(compact.systemPrompt.contains("TAIL_MARKER"));
        assertTrue("compact prompt must cap text_before tail to 160 chars",
                compact.systemPrompt.length()
                        <= NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT.length() + 160 + 40);
        assertEquals("hola mundo", compact.userPrompt);
    }
}
