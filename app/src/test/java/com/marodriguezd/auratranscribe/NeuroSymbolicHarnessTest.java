package com.marodriguezd.auratranscribe;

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
    public void orderGuardRejectsPermutedSentences() {
        NeuroSymbolicHarness.PreResult p = pre("primero reviso el correo de la mañana. "
                + "después preparo el informe de ventas. "
                + "por último llamo al cliente para confirmar.");

        // Adjacent swap: same words, same length, no invariant touched —
        // only the order guard can catch this.
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_ORDER, p,
                "Después preparo el informe de ventas. "
                        + "Primero reviso el correo de la mañana. "
                        + "Por último llamo al cliente para confirmar.");

        // The shape observed in daily use: the output opens with what
        // was dictated last.
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_ORDER, p,
                "Por último llamo al cliente para confirmar. "
                        + "Primero reviso el correo de la mañana. "
                        + "Después preparo el informe de ventas.");
    }

    @Test
    public void orderGuardAcceptsLegitimateCleanupInTheSameOrder() {
        NeuroSymbolicHarness.PreResult p = pre("bueno pues mañana reviso el informe "
                + "y luego llamo a maría. el presupuesto es de 100 euros y no hay "
                + "ninguna prisa. después envío el resumen al equipo.");

        // Fillers dropped, capitalisation and punctuation fixed, accents
        // restored — every sentence still in its place.
        NeuroSymbolicHarness.VerificationResult res = post(
                "Mañana reviso el informe y luego llamo a María. "
                        + "El presupuesto es de 100 euros y no hay ninguna prisa. "
                        + "Después envío el resumen al equipo.", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
    }

    @Test
    public void orderGuardAcceptsTwoSentencesMergedIntoOne() {
        NeuroSymbolicHarness.PreResult p = pre("reviso el correo por la mañana. "
                + "luego preparo el informe de ventas.");

        NeuroSymbolicHarness.VerificationResult res = post(
                "Reviso el correo por la mañana y luego preparo el informe de ventas.", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
    }

    @Test
    public void orderGuardIgnoresTextsWithoutTwoSentences() {
        NeuroSymbolicHarness.PreResult p = pre("solo una frase sin más contenido");
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED,
                post("Solo una frase sin más contenido.", p).verdict());
        assertTrue(NeuroSymbolicHarness.preservesSentenceOrder(
                "una sola frase aquí", "Aquí una sola frase."));
    }

    @Test
    public void refinementBudgetIsTwiceTheGenerationCeilingInTokens() {
        assertEquals(2 * DeviceMemoryPolicy.MAX_ADAPTIVE_TOKENS,
                NeuroSymbolicHarness.LLM_REFINEMENT_MAX_INPUT_TOKENS);
        // Alphabetic text estimates at 2.0 chars/token: the boundary is
        // 2,048 characters, and one more token crosses it.
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(repeat('a', 2048)));
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(repeat('a', 2050)));
        // CJK text estimates at 1.0 char/token: the same token budget is
        // crossed at 1,025 characters.
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(repeat('漢', 1024)));
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(repeat('漢', 1025)));
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(""));
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(null));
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

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }

    private static String reconstruct(java.util.List<NeuroSymbolicHarness.TextChunk> chunks) {
        StringBuilder sb = new StringBuilder();
        for (NeuroSymbolicHarness.TextChunk chunk : chunks) {
            sb.append(chunk.separatorBefore).append(chunk.text);
        }
        return sb.toString();
    }

    @Test
    public void estimateTokensIsConservativeAndCountsTemplateOverhead() {
        assertEquals(0, NeuroSymbolicHarness.estimateTokens(null));
        assertEquals(0, NeuroSymbolicHarness.estimateTokens(""));
        assertEquals(1, NeuroSymbolicHarness.estimateTokens("ab"));
        assertEquals(2, NeuroSymbolicHarness.estimateTokens("abc"));
        assertEquals(50, NeuroSymbolicHarness.estimateTokens(repeat('x', 100)));
        assertEquals(2 + 1 + NeuroSymbolicHarness.CHAT_TEMPLATE_OVERHEAD_TOKENS,
                NeuroSymbolicHarness.estimatePromptTokens("abcd", "ef"));
    }

    @Test
    public void estimateTokensCountsCjkTextAtOneTokenPerCharacter() {
        // The shipped tokenizers emit roughly one token per CJK
        // character: the alphabetic divisor would claim half of this
        // string's real cost and could declare a fit the engine then
        // refuses, so a predominantly CJK text counts at 1.0.
        String han = "语音转写后处理器把文本整理";
        assertEquals(han.length(), NeuroSymbolicHarness.estimateTokens(han));
        assertEquals(han.length() + 4 + NeuroSymbolicHarness.CHAT_TEMPLATE_OVERHEAD_TOKENS,
                NeuroSymbolicHarness.estimatePromptTokens(han, "一二三四"));
        // The shipped Chinese compact prompt estimates at its full
        // character count for the same reason.
        String zhCompact = LocalizedRefinementPrompts.compactPrompt("zh");
        assertEquals(zhCompact.length(), NeuroSymbolicHarness.estimateTokens(zhCompact));
        // A minority of CJK characters in alphabetic text keeps the
        // conservative alphabetic divisor.
        assertEquals(50, NeuroSymbolicHarness.estimateTokens(repeat('x', 97) + "语音转"));
    }

    @Test
    public void contextSizeForFitKeepsConfiguredWhenItFitsAndStepsUpOtherwise() {
        // 400 + 512 + 8 = 920 <= 1024: the configured size is kept.
        assertEquals(1024, NeuroSymbolicHarness.contextSizeForFit(1024, 400, 512));
        // 900 + 512 + 8 = 1420: the next 256-token step above the need.
        assertEquals(1536, NeuroSymbolicHarness.contextSizeForFit(1024, 900, 512));
        // A configured size above the need is never lowered.
        assertEquals(2048, NeuroSymbolicHarness.contextSizeForFit(2048, 100, 64));
        // The bridge ceiling caps the raise.
        assertEquals(4096, NeuroSymbolicHarness.contextSizeForFit(1024, 100000, 512));
        assertTrue(NeuroSymbolicHarness.promptFitsContext(500, 512, 1024));
        assertFalse(NeuroSymbolicHarness.promptFitsContext(510, 512, 1024));
    }

    @Test
    public void worstCaseAssembledPromptTokensBoundsStoredBodies() {
        // No body: only the /no_think system prompt and a whole
        // budget of dictation can ever be assembled.
        assertEquals(1045, NeuroSymbolicHarness.worstCaseAssembledPromptTokens(null));
        assertEquals(1045, NeuroSymbolicHarness.worstCaseAssembledPromptTokens(""));
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(null));

        // A plain instruction rides with the dictation as the user
        // message: the dictation budget dominates the bound.
        assertEquals(1057,
                NeuroSymbolicHarness.worstCaseAssembledPromptTokens("Rewrite the transcript."));
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext("Rewrite the transcript."));

        // An injected body swaps the user message for the fixed
        // instruction; the dictation rides inside the system prompt.
        assertEquals(2098, NeuroSymbolicHarness.worstCaseAssembledPromptTokens("${output}"));
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext("${output}"));

        // The D3 first-pass witness body: ~5,300 alphabetic characters
        // and no placeholder. Its worst case (2,655 + 1,024 + 16)
        // crosses the 3,576 bound, so it can no longer be stored.
        String witness = repeat('a', 5300);
        assertEquals(3695, NeuroSymbolicHarness.worstCaseAssembledPromptTokens(witness));
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(witness));

        // The alphabetic boundary: 5,062 characters fit exactly
        // (2,536 + 1,024 + 16 = 3,576); two more do not.
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(repeat('a', 5062)));
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(repeat('a', 5064)));
    }

    @Test
    public void worstCaseAssembledPromptTokensCountsEveryPlaceholder() {
        // Render substitutes EVERY ${output}: four of them carry the
        // dictation four times and blow the bound on their own.
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(
                "${output} ${output} ${output} ${output}"));

        // Context placeholders are charged at their caps (500 for the
        // selection): two of them in a 2,000-character body are
        // conservatively over the bound even though the body alone
        // would fit, while one in a short body fits easily.
        String withSelections = repeat('a', 1968) + "${selected_text}${selected_text}";
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(withSelections));
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(
                "Use this context: ${selected_text}"));

        // A predominantly CJK body is charged at one token per
        // character: 1,464 characters plus the injection fit; 1,480
        // do not.
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(
                repeat('汉', 1464) + "${output}"));
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(
                repeat('汉', 1480) + "${output}"));
    }

    @Test
    public void splitIntoChunksRespectsBudgetAndReconstructsTheInput() {
        String text = "Primera frase del dictado. Segunda frase con algo más de texto.\n"
                + "Un segundo párrafo completo. Y otra frase final.";
        java.util.List<NeuroSymbolicHarness.TextChunk> chunks =
                NeuroSymbolicHarness.splitIntoChunks(text, 60);
        assertTrue(chunks.size() > 1);
        for (NeuroSymbolicHarness.TextChunk chunk : chunks) {
            assertTrue("chunk over budget: " + chunk.text.length(),
                    chunk.text.length() <= 60);
        }
        assertEquals("", chunks.get(0).separatorBefore);
        assertEquals(text, reconstruct(chunks));
    }

    @Test
    public void splitIntoChunksHardSplitsASingleOverlongWord() {
        String word = repeat('a', 250);
        java.util.List<NeuroSymbolicHarness.TextChunk> chunks =
                NeuroSymbolicHarness.splitIntoChunks(word, 100);
        assertEquals(3, chunks.size());
        assertEquals(100, chunks.get(0).text.length());
        assertEquals(100, chunks.get(1).text.length());
        assertEquals(50, chunks.get(2).text.length());
        assertEquals(word, reconstruct(chunks));
    }

    @Test
    public void splitIntoChunksKeepsShortAndEmptyTextWhole() {
        java.util.List<NeuroSymbolicHarness.TextChunk> chunks =
                NeuroSymbolicHarness.splitIntoChunks("hola mundo", 100);
        assertEquals(1, chunks.size());
        assertEquals("hola mundo", chunks.get(0).text);
        assertEquals("", chunks.get(0).separatorBefore);
        assertTrue(NeuroSymbolicHarness.splitIntoChunks("", 100).isEmpty());
        assertTrue(NeuroSymbolicHarness.splitIntoChunks(null, 100).isEmpty());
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

    @Test
    public void localPromptCarriesNoThinkDirectiveOnBothPromptPaths() {
        // Default built-in path: the assembled system prompt (compact
        // prompt, with or without cursor context) ends with the
        // directive, so the local engine never starts a reasoning pass.
        NeuroSymbolicHarness.LocalPrompt compact =
                NeuroSymbolicHarness.buildLocalPrompt(
                        "ignored built-in", true, "hola mundo",
                        DictationContext.EMPTY, false);
        assertTrue(compact.systemPrompt.endsWith(
                NeuroSymbolicHarness.NO_THINK_DIRECTIVE));

        // Custom-profile path: the user's own rendered prompt gains the
        // directive too — it is a property of the local engine path,
        // not of one prompt body.
        NeuroSymbolicHarness.LocalPrompt custom =
                NeuroSymbolicHarness.buildLocalPrompt(
                        "Fix grammar: ${output}", false, "hola mundo",
                        DictationContext.EMPTY, false);
        assertTrue(custom.systemPrompt.contains(
                NeuroSymbolicHarness.NO_THINK_DIRECTIVE));

        // The directive is appended at assembly time only: the shared
        // compact constant does not carry it, so a prompt body resolved
        // for the cloud path (the same default text) never contains it.
        assertFalse(NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT.contains(
                NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
    }

    @Test
    public void compactLocalPromptConvertsUnambiguousNumberWordsToDigits() {
        // The compact prompt must carry the same rule as the factory
        // pp_default_prompt. An earlier wording listed "numbers" among
        // the things to keep unchanged, which forbade exactly that and
        // left "mil novecientos ochenta y dos" spelled out forever.
        assertTrue(NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT.contains(
                "Turn quantities expressed in words into digits when they are unambiguous"));
        assertFalse(NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT.contains(
                "negations, numbers, URLs"));
    }
}
