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

    // ------------------------------------------------------------------
    // clip1 battery (2026-12-27): the 335-character Unamuno poem whose
    // on-device refinement was discarded by a FALLBACK_* verdict in the
    // production build while short dictations refined fine. The input
    // is a single unpunctuated sentence with no digits, no negations
    // and no URLs, so the NUMBERS / NEGATION / URL guards are inert on
    // it and the ORDER guard — which needs two sentences on the input
    // side — cannot fire either. These tests pin what each guard
    // actually does with plausible small-model outputs at this size.
    // ------------------------------------------------------------------

    private static final String CLIP1 =
            "Cuanto sobre mi frente y solas nubes brillando un punto al sol entre mis "
                    + "sueños desfilaron como aves peregrinas de su canto al compás llevando "
                    + "el vuelo y al querer enjaularlas yo en palabras del olvido a los montes "
                    + "se me fueron por cada uno de estos pobres cantos hijos del alma que con "
                    + "ella os dejo cuantos en el primer bajido endeble";

    private static final String CLIP1_PUNCTUATED =
            "Cuanto sobre mi frente y solas nubes brillando, un punto al sol, entre mis "
                    + "sueños desfilaron como aves peregrinas, de su canto al compás llevando "
                    + "el vuelo, y al querer enjaularlas yo en palabras del olvido, a los montes "
                    + "se me fueron, por cada uno de estos pobres cantos, hijos del alma, que "
                    + "con ella os dejo, cuantos en el primer bajido endeble.";

    @Test
    public void clip1FixtureSurvivesPreProcessVerbatim() {
        NeuroSymbolicHarness.PreResult p = pre(CLIP1);
        assertEquals(335, CLIP1.length());
        assertEquals(CLIP1, p.cleanedText);
        assertEquals(CLIP1, p.deterministicFallbackText);
    }

    @Test
    public void clip1FaithfulPunctuatedParagraphIsAccepted() {
        NeuroSymbolicHarness.VerificationResult res = post(CLIP1_PUNCTUATED, pre(CLIP1));
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals(CLIP1_PUNCTUATED, res.finalText());
    }

    @Test
    public void clip1FaithfulVerseLayoutIsAccepted() {
        String verses =
                "Cuanto sobre mi frente\n"
                        + "y solas nubes brillando\n"
                        + "un punto al sol,\n"
                        + "entre mis sueños desfilaron\n"
                        + "como aves peregrinas,\n"
                        + "de su canto al compás\n"
                        + "llevando el vuelo,\n"
                        + "y al querer enjaularlas yo\n"
                        + "en palabras del olvido,\n"
                        + "a los montes se me fueron,\n"
                        + "por cada uno de estos pobres cantos,\n"
                        + "hijos del alma,\n"
                        + "que con ella os dejo,\n"
                        + "cuantos en el primer bajido endeble.";
        NeuroSymbolicHarness.VerificationResult res = post(verses, pre(CLIP1));
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals(verses, res.finalText());
    }

    @Test
    public void clip1FaithfulSentenceSegmentationIsAccepted() {
        String segmented =
                "Cuanto sobre mi frente y solas nubes brillando un punto al sol. "
                        + "Entre mis sueños desfilaron como aves peregrinas, de su canto al "
                        + "compás llevando el vuelo. Y al querer enjaularlas yo en palabras "
                        + "del olvido, a los montes se me fueron. Por cada uno de estos pobres "
                        + "cantos, hijos del alma, que con ella os dejo, cuantos en el primer "
                        + "bajido endeble.";
        NeuroSymbolicHarness.VerificationResult res = post(segmented, pre(CLIP1));
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals(segmented, res.finalText());
    }

    @Test
    public void clip1BorderlineVariantsAreAccepted() {
        NeuroSymbolicHarness.PreResult p = pre(CLIP1);

        // A clause moved inside the same single sentence: the order
        // guard compares sentences, and the input has only one.
        String clauseMoved =
                "Cuanto sobre mi frente y solas nubes brillando, un punto al sol, entre "
                        + "mis sueños, de su canto al compás llevando el vuelo, desfilaron "
                        + "como aves peregrinas, y al querer enjaularlas yo en palabras del "
                        + "olvido, a los montes se me fueron, por cada uno de estos pobres "
                        + "cantos, hijos del alma, que con ella os dejo, cuantos en el primer "
                        + "bajido endeble.";
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED,
                post(clauseMoved, p).verdict());

        // The opening verse echoed once at the end: inside the length
        // band, and a single echo is not the loop guard's 3x pattern.
        String echoed = CLIP1_PUNCTUATED
                + " Cuanto sobre mi frente y solas nubes brillando un punto al sol.";
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED,
                post(echoed, p).verdict());

        // The faithful text wrapped in guillemets: stripped as a
        // spurious wrapping, then accepted.
        NeuroSymbolicHarness.VerificationResult quoted =
                post("«" + CLIP1_PUNCTUATED + "»", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, quoted.verdict());
        assertEquals(CLIP1_PUNCTUATED, quoted.finalText());
    }

    @Test
    public void clip1SummaryCollapseIsRejectedByLength() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, pre(CLIP1),
                "El poeta ve pasar los cantos sobre su frente como aves peregrinas y, "
                        + "al querer encerrarlos en palabras, se le escapan a los montes.");
    }

    @Test
    public void clip1DoubledPoemIsRejectedByLength() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, pre(CLIP1),
                CLIP1 + " " + CLIP1_PUNCTUATED);
    }

    @Test
    public void clip1DegenerateVerseLoopIsRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP, pre(CLIP1),
                "Cuanto sobre mi frente y solas nubes brillando, un punto al sol, entre "
                        + "mis sueños desfilaron como aves peregrinas, de su canto al compás "
                        + "llevando el vuelo, y al querer enjaularlas yo en palabras del "
                        + "olvido, a los montes se me fueron, por cada uno de estos pobres "
                        + "cantos, hijos del alma, que con ella os dejo, cuantos en el primer "
                        + "bajido endeble, en el primer bajido endeble, en el primer bajido "
                        + "endeble, en el primer bajido endeble.");
    }

    @Test
    public void clip1AnswerTrappedInThinkBlockIsRejectedAsEmpty() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_EMPTY, pre(CLIP1),
                "<think>" + CLIP1_PUNCTUATED + "</think>");
    }

    // ------------------------------------------------------------------
    // Long faithful prose (~337 chars) carrying every invariant the
    // poem lacks — digits, a negation, an email, five sentences — so
    // each guard's rejection is exercised at clip1's size too.
    // ------------------------------------------------------------------

    private static final String LONG_PROSE =
            "el tren sale mañana a las 9 y no podemos perderlo. la reunión con el "
                    + "cliente es a las 11 en su oficina de valencia. el billete cuesta 48 "
                    + "euros y la confirmación va a reservas@agencia.com antes de cerrar la "
                    + "oficina. después comeremos "
                    + "con el equipo en el restaurante de siempre. por la tarde revisaremos "
                    + "el contrato con calma y cerraremos los flecos del presupuesto.";

    private static final String LONG_PROSE_CLEAN =
            "El tren sale mañana a las 9 y no podemos perderlo. La reunión con el "
                    + "cliente es a las 11 en su oficina de Valencia. El billete cuesta 48 "
                    + "euros y la confirmación va a reservas@agencia.com antes de cerrar la "
                    + "oficina. Después comeremos "
                    + "con el equipo en el restaurante de siempre. Por la tarde revisaremos "
                    + "el contrato con calma y cerraremos los flecos del presupuesto.";

    @Test
    public void longProseFaithfulCleanupIsAccepted() {
        NeuroSymbolicHarness.VerificationResult res = post(LONG_PROSE_CLEAN, pre(LONG_PROSE));
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertEquals(LONG_PROSE_CLEAN, res.finalText());
    }

    @Test
    public void longProsePermutedSentencesAreRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_ORDER, pre(LONG_PROSE),
                "Por la tarde revisaremos el contrato con calma y cerraremos los flecos "
                        + "del presupuesto. El tren sale mañana a las 9 y no podemos "
                        + "perderlo. La reunión con el cliente es a las 11 en su oficina de "
                        + "Valencia. El billete cuesta 48 euros y la confirmación va a "
                        + "reservas@agencia.com antes de cerrar la oficina. Después "
                        + "comeremos con el equipo en el restaurante de siempre.");
    }

    @Test
    public void longProseCorruptedOrDroppedNumbersAreRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, pre(LONG_PROSE),
                LONG_PROSE_CLEAN.replace("48 euros", "50 euros"));
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NUMBERS, pre(LONG_PROSE),
                LONG_PROSE_CLEAN.replace("cuesta 48 euros", "cuesta mucho dinero"));
    }

    @Test
    public void longProseDroppedNegationIsRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_NEGATION, pre(LONG_PROSE),
                LONG_PROSE_CLEAN.replace("y no podemos perderlo", "y podemos perderlo"));
    }

    @Test
    public void sentenceFinalEmailIsNotAnInvariantToken() {
        // Characterization (2026-12-27): EMAIL_PATTERN's trailing
        // lookahead refuses a match followed by '.', so an email that
        // ends its sentence — a natural shape in punctuated dictation —
        // never enters the invariant snapshot and the URL/email guard
        // has nothing to protect. Mid-sentence it extracts as expected,
        // which is why the prose fixture keeps its email mid-sentence.
        assertTrue(NeuroSymbolicHarness.extractUrlsAndEmails(
                "la confirmación va a reservas@agencia.com.").isEmpty());
        assertTrue(NeuroSymbolicHarness.extractUrlsAndEmails(
                "la confirmación va a reservas@agencia.com antes de cerrar")
                .contains("reservas@agencia.com"));
    }

    @Test
    public void longProseDroppedEmailIsRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_URL_EMAIL, pre(LONG_PROSE),
                LONG_PROSE_CLEAN.replace("va a reservas@agencia.com",
                        "va a la dirección de la agencia"));
    }

    @Test
    public void longProseDegenerateLoopIsRejected() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LOOP, pre(LONG_PROSE),
                LONG_PROSE_CLEAN + " El tren sale mañana, el tren sale mañana, "
                        + "el tren sale mañana.");
    }

    @Test
    public void longProseSummaryCollapseIsRejectedByLength() {
        assertFallback(NeuroSymbolicHarness.Verdict.FALLBACK_LENGTH, pre(LONG_PROSE),
                "Mañana vamos en tren a Valencia para reunirnos con el cliente y "
                        + "comer con el equipo.");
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

    // D1 (device, 2027-01-01, draft 1.5.0): the no-think directive
    // buildLocalPrompt appends to every local system prompt leaked
    // into delivered text at the segmented route's seams. The
    // generation opens by echoing the tail of its own system prompt —
    // the previous window's last sentence, its full stop softened to
    // a comma — followed by the directive itself and the window's own
    // refined text. Every standing guard is blind to that shape: the
    // segment-echo gate needs an UNPUNCTUATED candidate, the order
    // guard needs two input sentences to compare, the length band
    // admits a sentence-sized echo, and the negation pattern's
    // underscore lookarounds never see the "no" inside the token.
    // The invariant these tests pin: the refinement may never
    // INTRODUCE the directive — a dictation that itself carries the
    // token stays faithful and acceptable. (The rejection verdict
    // is asserted behaviourally here — not accepted, deterministic
    // text delivered — so this battery compiles and fails on the
    // unfixed harness for the behavioural reason.)

    private static void assertDirectiveRejected(
            NeuroSymbolicHarness.PreResult p, String candidate) {
        NeuroSymbolicHarness.VerificationResult res = post(candidate, p);
        assertFalse("a candidate that introduces the prompt directive "
                        + "must not be accepted",
                res.verdict() == NeuroSymbolicHarness.Verdict.ACCEPTED);
        assertEquals(p.deterministicFallbackText, res.finalText());
    }

    @Test
    public void postVerifyRejectsDirectiveEchoedAheadOfAnUnpunctuatedWindow() {
        // The Unamuno shape, with the strings the device delivered:
        // the window's raw text is unpunctuated verse, so the order
        // guard has nothing to compare and the length band is the
        // only standing check the echo must pass — and it passes it.
        NeuroSymbolicHarness.PreResult p = pre(
                "cuántos en el primer bajido endeble faltos de aire de ritmo se murieron "
                        + "estos que os doy logré sacar a vida y a luchar por la eterna "
                        + "aquí os los dejo quieren vivir cantar en vuestras mentes");
        assertDirectiveRejected(p,
                "Cuanto sobre mi frente hizo las nubes, brillando un punto al sol entre "
                        + "mis sueños, desfilaron como aves peregrinas, de su canto al "
                        + "compás llevando el vuelo, / no_think cuántos en el primer "
                        + "bajido endeble, faltos de aire, de ritmo, se murieron.");
    }

    @Test
    public void postVerifyRejectsDirectiveEchoedAheadOfASingleSentenceWindow() {
        // The segmented-corpus shape: the window is one long
        // sentence, so the order guard again has fewer than two
        // input sentences, and the echo rides in front of a faithful
        // refinement of the window itself.
        NeuroSymbolicHarness.PreResult p = pre(
                "guardé la cuerda y las provisiones en el bolsillo lateral porque la "
                        + "idea era llegar al refugio antes de que cayera la primera "
                        + "luz del día sobre el valle.");
        assertDirectiveRejected(p,
                "Salimos de casa antes del amanecer con las mochilas ligeras, "
                        + "/ no_think Guardé la cuerda y las provisiones en el bolsillo "
                        + "lateral porque la idea era llegar al refugio antes de que "
                        + "cayera la primera luz del día sobre el valle.");
    }

    @Test
    public void postVerifyAcceptsTheDirectiveWhenTheDictationItselfCarriesIt() {
        // The invariant is about introduction, not presence: a
        // dictation about the token keeps it, faithfully.
        NeuroSymbolicHarness.PreResult p = pre(
                "esto menciona /no_think como texto citado del sistema");
        NeuroSymbolicHarness.VerificationResult res = post(
                "Esto menciona /no_think como texto citado del sistema.", p);
        assertEquals(NeuroSymbolicHarness.Verdict.ACCEPTED, res.verdict());
        assertTrue(res.finalText().contains("/no_think"));
    }
}
