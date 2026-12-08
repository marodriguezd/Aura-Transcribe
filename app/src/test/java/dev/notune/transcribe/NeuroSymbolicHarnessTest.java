package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NeuroSymbolicHarnessTest {

    private static final DictationContext NONE = DictationContext.EMPTY;

    private static NeuroSymbolicHarness.PreResult pre(String text) {
        return NeuroSymbolicHarness.preProcess(text, NONE, false);
    }

    private static NeuroSymbolicHarness.VerificationResult post(String candidate,
                                                               NeuroSymbolicHarness.PreResult p) {
        return NeuroSymbolicHarness.postVerify(candidate, p, NONE, false);
    }

    private static void assertFallback(NeuroSymbolicHarness.Verdict expected,
                                      NeuroSymbolicHarness.PreResult p, String candidate) {
        NeuroSymbolicHarness.VerificationResult res = post(candidate, p);
        assertEquals(expected, res.verdict());
        assertEquals(p.deterministicFallbackText, res.finalText());
    }

    @Test
    public void preProcessCollapsesAdjacentStuttersWhileKeepingNumbers() {
        NeuroSymbolicHarness.PreResult es = pre("  el   el archivo  de  10 10 megas  ");
        assertEquals("el archivo de 10 10 megas", es.cleanedText);
        assertEquals("el archivo de 10 10 megas", es.deterministicFallbackText);
        assertEquals("The script works", pre("The the the script works").cleanedText);
    }

    @Test
    public void postVerifyStripsChatterPreamblesFencesAndSpuriousQuotes() {
        NeuroSymbolicHarness.PreResult p = pre("hola mundo esto es una prueba");

        NeuroSymbolicHarness.VerificationResult en = post(
                " thinkingreasoning</think>\n```\nHere is the corrected text: \"Hola mundo, esto es una prueba.\"\n```", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, en.verdict());
        assertEquals("Hola mundo, esto es una prueba.", en.finalText());

        NeuroSymbolicHarness.VerificationResult es = post(
                "Aquí tienes el texto corregido:\n«Hola mundo, esto es una prueba.»", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, es.verdict());
        assertEquals("Hola mundo, esto es una prueba.", es.finalText());

        NeuroSymbolicHarness.PreResult quotedPre = pre("\"hola mundo\"");
        NeuroSymbolicHarness.VerificationResult quoted = post("\"Hola mundo.\"", quotedPre);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, quoted.verdict());
        assertEquals("\"Hola mundo.\"", quoted.finalText());

        assertFalse(en.toString().contains("Hola mundo"));
        assertFalse(p.toString().contains("hola mundo"));
    }

    @Test
    public void repetitionLoopGuardRejectsLoopsInBothDictationAndVoiceEditModes() {
        String loop = "we need to check the build logs check the build logs check the build logs";
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP,
                pre("we need to check the build logs right now"), loop);

        DictationContext edit = DictationContext.of("com.notes", "", "Check the build logs.");
        NeuroSymbolicHarness.PreResult editPre =
                NeuroSymbolicHarness.preProcess("make this shorter", edit, true);
        NeuroSymbolicHarness.VerificationResult editRes =
                NeuroSymbolicHarness.postVerify(loop, editPre, edit, true);
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP, editRes.verdict());
        assertEquals(editPre.deterministicFallbackText, editRes.finalText());
    }

    @Test
    public void lengthRatioGuardRejectsHallucinatedExplosionsAndTruncations() {
        NeuroSymbolicHarness.PreResult p =
                pre("please send the quarterly report before friday afternoon");
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, p,
                "Please send the quarterly report before Friday afternoon. Also remember to attach every "
                        + "single spreadsheet, chart, appendix, executive summary, and follow-up meeting "
                        + "agenda for the entire board.");
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, p, "Send it.");
    }

    @Test
    public void numberPreservationAllowsFormattingChangesButRejectsCorruptedDigits() {
        NeuroSymbolicHarness.PreResult p = pre("el presupuesto de 2026 es de 10000 euros");

        NeuroSymbolicHarness.VerificationResult formatted =
                post("El presupuesto de 2026 es de 10.000 euros.", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, formatted.verdict());
        assertEquals("El presupuesto de 2026 es de 10.000 euros.", formatted.finalText());

        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, p,
                "El presupuesto de 2024 es de 10.000 euros.");
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, p,
                "El presupuesto de 2026 es de muchos euros.");
    }

    @Test
    public void negationGuardRejectsDroppedSpanishAndEnglishNegations() {
        NeuroSymbolicHarness.PreResult es = pre("no quiero desplegar hoy");
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NEGATION, es, "Quiero desplegar hoy.");

        NeuroSymbolicHarness.PreResult en = pre("do not merge this branch yet");
        assertEquals(NeuroSymbolicHarness.Verdict.FALLBACK_NEGATION,
                post("Merge this branch yet.", en).verdict());

        NeuroSymbolicHarness.VerificationResult kept = post("Don't merge this branch yet.", en);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, kept.verdict());
        assertEquals("Don't merge this branch yet.", kept.finalText());
    }

    @Test
    public void restoresProtectedTokenCasingAndEnforcesUrlEmailPreservation() {
        NeuroSymbolicHarness.PreResult p = pre("run PostProcessor with camelCase snake_case Q4_K_M "
                + "--force and check https://example.com/docs or dev@example.com");

        NeuroSymbolicHarness.VerificationResult repaired = post("Run postprocessor with camelcase "
                + "SNAKE_CASE q4_k_m --FORCE and check https://example.com/docs or dev@example.com.", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, repaired.verdict());
        assertEquals("Run PostProcessor with camelCase snake_case Q4_K_M --force and check "
                + "https://example.com/docs or dev@example.com.", repaired.finalText());

        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_URL_EMAIL, p, "Run PostProcessor with "
                + "camelCase snake_case Q4_K_M --force and check the docs or dev@example.com.");
    }

    @Test
    public void cursorContinuationAlignmentLowercasesMidSentenceButRespectsBoundariesAndAcronyms() {
        DictationContext midSentence = DictationContext.of("com.notes", "Mañana revisamos el ", "");
        NeuroSymbolicHarness.PreResult p =
                NeuroSymbolicHarness.preProcess("script de despliegue", midSentence, false);

        NeuroSymbolicHarness.VerificationResult aligned =
                NeuroSymbolicHarness.postVerify("Script de despliegue.", p, midSentence, false);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, aligned.verdict());
        assertEquals("script de despliegue.", aligned.finalText());

        for (String boundary : new String[]{"Hola. ", "Listo! ", "Seguro? ", ""}) {
            DictationContext ctx = DictationContext.of("com.notes", boundary, "");
            assertEquals(boundary + "keeps capitalization", "Script de despliegue.",
                    NeuroSymbolicHarness.postVerify("Script de despliegue.", p, ctx, false).finalText());
        }

        NeuroSymbolicHarness.PreResult pronoun = NeuroSymbolicHarness.preProcess("I will check it", midSentence, false);
        assertEquals("I will check it.",
                NeuroSymbolicHarness.postVerify("I will check it.", pronoun, midSentence, false).finalText());

        NeuroSymbolicHarness.PreResult acronym = NeuroSymbolicHarness.preProcess("JNI bridge works", midSentence, false);
        assertEquals("JNI bridge works.",
                NeuroSymbolicHarness.postVerify("JNI bridge works.", acronym, midSentence, false).finalText());
    }

    @Test
    public void voiceEditModeBypassesDictationFaithfulnessButStillSanitizes() {
        DictationContext ctx = DictationContext.of("com.notes", "",
                "No quiero desplegar la versión 2026 todavía.");
        NeuroSymbolicHarness.PreResult p =
                NeuroSymbolicHarness.preProcess("translate to English and make it very short", ctx, true);

        NeuroSymbolicHarness.VerificationResult res =
                NeuroSymbolicHarness.postVerify("Result: \"Hold the release.\"", p, ctx, true);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals("Hold the release.", res.finalText());
    }

    @Test
    public void buildLocalPromptCapsTextBeforeTo160CharsAndUsesCompactDefaultPrompt() {
        StringBuilder longBefore = new StringBuilder();
        for (int i = 0; i < 300; i++) longBefore.append('a');
        longBefore.append("TAIL_MARKER");
        DictationContext ctx = DictationContext.of("com.notes", longBefore.toString(), "");

        NeuroSymbolicHarness.LocalPrompt compact =
                NeuroSymbolicHarness.buildLocalPrompt("ignored built-in", true, "hola mundo", ctx, false);
        assertTrue(compact.systemPrompt.contains(NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT));
        assertTrue(compact.systemPrompt.contains("TAIL_MARKER"));
        assertTrue(compact.systemPrompt.length()
                <= NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT.length() + 200);
        assertEquals("hola mundo", compact.userPrompt);
    }
}
