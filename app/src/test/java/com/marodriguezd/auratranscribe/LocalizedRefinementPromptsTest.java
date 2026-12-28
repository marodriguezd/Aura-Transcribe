package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pins the localised refinement prompts: selection by dictation
 * language, coverage of every language × profile, the English
 * fallback, the placeholder and {@code /no_think} invariants, and the
 * token budget — no localised prompt may be longer than the English
 * text it replaces, because the local context is 1024 tokens and the
 * harness chunks against it.
 */
public class LocalizedRefinementPromptsTest {

    private static final String[] LANGUAGES = {"en", "es", "de", "fr", "it", "zh"};
    private static final String[] PRESET_IDS = {
            PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID, PromptProfiles.VERY_CASUAL_ID,
            PromptProfiles.EXCITED_ID};

    /** In/out example labels per language, as the few-shots print them. */
    private static final Map<String, String[]> EXAMPLE_LABELS = new LinkedHashMap<>();
    static {
        EXAMPLE_LABELS.put("en", new String[]{"Input:", "Output:"});
        EXAMPLE_LABELS.put("es", new String[]{"Entrada:", "Salida:"});
        EXAMPLE_LABELS.put("de", new String[]{"Eingabe:", "Ausgabe:"});
        EXAMPLE_LABELS.put("fr", new String[]{"Entrée :", "Sortie :"});
        EXAMPLE_LABELS.put("it", new String[]{"Ingresso:", "Uscita:"});
        EXAMPLE_LABELS.put("zh", new String[]{"输入：", "输出："});
    }

    // Selection

    @Test
    public void normalizeLanguageKeepsTheSixAndDropsEverythingElse() {
        assertEquals("es", LocalizedRefinementPrompts.normalizeLanguage("es-ES"));
        assertEquals("en", LocalizedRefinementPrompts.normalizeLanguage("en_US"));
        assertEquals("de", LocalizedRefinementPrompts.normalizeLanguage("DE"));
        assertEquals("fr", LocalizedRefinementPrompts.normalizeLanguage("fr-FR"));
        assertEquals("it", LocalizedRefinementPrompts.normalizeLanguage("it"));
        assertEquals("zh", LocalizedRefinementPrompts.normalizeLanguage("zh-Hans-CN"));
        assertNull(LocalizedRefinementPrompts.normalizeLanguage("auto"));
        assertNull(LocalizedRefinementPrompts.normalizeLanguage(""));
        assertNull(LocalizedRefinementPrompts.normalizeLanguage(null));
        assertNull(LocalizedRefinementPrompts.normalizeLanguage("pt-PT"));
        assertNull(LocalizedRefinementPrompts.normalizeLanguage("ja-JP"));
    }

    @Test
    public void selectLanguagePrefersThePinnedModelLanguageThenTheDevicePrior() {
        assertEquals("es", LocalizedRefinementPrompts.selectLanguage("es-ES", "en-US"));
        assertEquals("de", LocalizedRefinementPrompts.selectLanguage("auto", "de-DE"));
        assertEquals("fr", LocalizedRefinementPrompts.selectLanguage(null, "fr-FR"));
        assertNull(LocalizedRefinementPrompts.selectLanguage("auto", "pt-PT"));
        assertNull(LocalizedRefinementPrompts.selectLanguage(null, null));
    }

    // Coverage: every language × profile yields a localised prompt

    @Test
    public void everyLanguageHasACompactPromptWithTwoExamples() {
        for (String language : LANGUAGES) {
            String compact = LocalizedRefinementPrompts.compactPrompt(language);
            assertTrue("compact missing for " + language, compact != null);
            String[] labels = EXAMPLE_LABELS.get(language);
            assertTrue("compact examples for " + language,
                    countOccurrences(compact, labels[0]) >= 2);
            assertTrue("compact example outputs for " + language,
                    countOccurrences(compact, labels[1]) >= 2);
        }
    }

    @Test
    public void everyPresetInEveryNonEnglishLanguageIsBasePlusLocalizedDelta() {
        for (String language : new String[]{"es", "de", "fr", "it", "zh"}) {
            String base = LocalizedRefinementPrompts.baseBody(language);
            assertTrue("base missing for " + language, base != null);
            String[] labels = EXAMPLE_LABELS.get(language);
            assertTrue("base examples for " + language,
                    countOccurrences(base, labels[0]) >= 2);
            for (String presetId : PRESET_IDS) {
                String body = LocalizedRefinementPrompts.presetBody(language, presetId);
                assertTrue("preset body missing for " + language + "/" + presetId, body != null);
                assertTrue(body.startsWith(base));
                assertTrue(body.endsWith(
                        LocalizedRefinementPrompts.styleDelta(language, presetId)));
            }
        }
    }

    @Test
    public void englishPresetsAndNonPresetsHaveNoCatalogBody() {
        // English presets keep the resolved resource body: it already is
        // the English original, examples included.
        for (String presetId : PRESET_IDS) {
            assertNull(LocalizedRefinementPrompts.presetBody("en", presetId));
        }
        for (String language : LANGUAGES) {
            assertNull(LocalizedRefinementPrompts.presetBody(
                    language, PromptProfiles.DEFAULT_ID));
            assertNull(LocalizedRefinementPrompts.presetBody(language, "my custom prompt"));
            assertNull(LocalizedRefinementPrompts.presetBody(language, null));
        }
        assertNull(LocalizedRefinementPrompts.compactPrompt(null));
        assertNull(LocalizedRefinementPrompts.compactPrompt("pt"));
    }

    // Placeholder and /no_think invariants

    @Test
    public void everyFullBaseCarriesTheOutputPlaceholderExactlyOnce() {
        for (String language : new String[]{"es", "de", "fr", "it", "zh"}) {
            String base = LocalizedRefinementPrompts.baseBody(language);
            assertEquals("placeholder count for " + language,
                    1, countOccurrences(base, "${output}"));
            assertTrue(base.endsWith("${output}"));
        }
    }

    @Test
    public void noCatalogPromptCarriesTheNoThinkDirective() {
        // The harness appends /no_think exactly once at assembly time;
        // a body that already carried it would double it.
        for (String language : LANGUAGES) {
            assertFalse(LocalizedRefinementPrompts.compactPrompt(language)
                    .contains(NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
            String base = LocalizedRefinementPrompts.baseBody(language);
            if (base != null) {
                assertFalse(base.contains(NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
            }
        }
    }

    @Test
    public void harnessAssemblesTheLocalizedCompactWithOneNoThink() {
        NeuroSymbolicHarness.LocalPrompt prompt = NeuroSymbolicHarness.buildLocalPrompt(
                "ignored built-in", true, "hola mundo", DictationContext.EMPTY, false, "es");
        assertTrue(prompt.systemPrompt.startsWith("Limpia la transcripción dictada"));
        assertTrue(prompt.systemPrompt.endsWith(NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
        assertEquals(1, countOccurrences(
                prompt.systemPrompt, NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
        assertEquals("hola mundo", prompt.userPrompt);
    }

    @Test
    public void harnessRendersTheLocalizedPresetBodyWithOneNoThink() {
        String body = LocalizedRefinementPrompts.presetBody("de", PromptProfiles.FORMAL_ID);
        NeuroSymbolicHarness.LocalPrompt prompt = NeuroSymbolicHarness.buildLocalPrompt(
                body, false, "wir treffen uns morgen", DictationContext.EMPTY, false, "de");
        assertTrue(prompt.systemPrompt.contains("wir treffen uns morgen"));
        assertTrue(prompt.systemPrompt.contains("Transkript:"));
        assertEquals(1, countOccurrences(
                prompt.systemPrompt, NeuroSymbolicHarness.NO_THINK_DIRECTIVE));
        assertEquals("Apply the instructions to the transcript above.", prompt.userPrompt);
    }

    @Test
    public void unknownLanguageFallsBackToTheShippedEnglishCompact() {
        for (String language : new String[]{null, "pt"}) {
            NeuroSymbolicHarness.LocalPrompt prompt = NeuroSymbolicHarness.buildLocalPrompt(
                    "ignored built-in", true, "hola mundo", DictationContext.EMPTY,
                    false, language);
            assertTrue(prompt.systemPrompt.contains(
                    NeuroSymbolicHarness.COMPACT_LOCAL_SYSTEM_PROMPT));
        }
    }

    // Token budget: nothing localised is longer than the English text
    // it replaces (measured against the shipped resources).

    @Test
    public void localizedPromptsStayWithinTheEnglishBudget() throws Exception {
        String englishBase = resourceString("pp_default_prompt");
        Map<String, Integer> englishDeltas = new LinkedHashMap<>();
        englishDeltas.put(PromptProfiles.FORMAL_ID, resourceString("pp_style_formal").length());
        englishDeltas.put(PromptProfiles.CASUAL_ID, resourceString("pp_style_casual").length());
        englishDeltas.put(PromptProfiles.VERY_CASUAL_ID,
                resourceString("pp_style_very_casual").length());
        englishDeltas.put(PromptProfiles.EXCITED_ID,
                resourceString("pp_style_excited").length());

        for (String language : LANGUAGES) {
            String compact = LocalizedRefinementPrompts.compactPrompt(language);
            assertTrue("compact over budget for " + language,
                    compact.length() <= englishBase.length());
        }
        for (String language : new String[]{"es", "de", "fr", "it", "zh"}) {
            String base = LocalizedRefinementPrompts.baseBody(language);
            assertTrue("base over budget for " + language,
                    base.length() <= englishBase.length());
            for (String presetId : PRESET_IDS) {
                String delta = LocalizedRefinementPrompts.styleDelta(language, presetId);
                assertTrue("delta over budget for " + language + "/" + presetId,
                        delta.length() <= englishDeltas.get(presetId));
                String body = LocalizedRefinementPrompts.presetBody(language, presetId);
                assertTrue("preset body over budget for " + language + "/" + presetId,
                        body.length() <= englishBase.length() + 2 + englishDeltas.get(presetId));
            }
        }
    }


    // The no-substitution doctrine (Miguel, 20 Dec): the LLM never
    // replaces a word; recognition correction belongs to the
    // deterministic stage that already ran. Every base states it.

    @Test
    public void everyBaseForbidsLexicalSubstitution() throws Exception {
        assertTrue(resourceString("pp_default_prompt")
                .contains("Never replace a word with a different word"));
        Map<String, String> markers = new LinkedHashMap<>();
        markers.put("es", "Nunca sustituyas una palabra por otra distinta");
        markers.put("de", "Ersetze niemals ein Wort durch ein anderes");
        markers.put("fr", "Ne remplace jamais un mot par un autre");
        markers.put("it", "Non sostituire mai una parola con un’altra");
        markers.put("zh", "绝不用另一个词替换任何词");
        for (Map.Entry<String, String> e : markers.entrySet()) {
            String base = LocalizedRefinementPrompts.baseBody(e.getKey());
            assertTrue("doctrine missing in base " + e.getKey(),
                    base != null && base.contains(e.getValue()));
            String compact = LocalizedRefinementPrompts.compactPrompt(e.getKey());
            String compactMarker = "es".equals(e.getKey())
                    ? "no sustituyas nunca una palabra por otra distinta"
                    : e.getValue();
            assertTrue("doctrine missing in compact " + e.getKey(),
                    compact != null && compact.contains(compactMarker));
        }
    }

    // The few-shot layer: one verified pair per register from
    // Miguel's own dictated corpus, Spanish presets only (the
    // corpus is his Spanish); the English style resources carry
    // the translated pairs so the budget stays symmetric.

    @Test
    public void spanishPresetsCarryTheirRegisterPair() throws Exception {
        assertTrue(LocalizedRefinementPrompts.presetBody("es", PromptProfiles.FORMAL_ID)
                .contains("la número 241"));
        assertTrue(LocalizedRefinementPrompts.presetBody("es", PromptProfiles.CASUAL_ID)
                .contains("las gotas de Kiri"));
        assertTrue(LocalizedRefinementPrompts.presetBody("es", PromptProfiles.VERY_CASUAL_ID)
                .contains("Monster Hunter"));
        assertTrue(LocalizedRefinementPrompts.presetBody("es", PromptProfiles.EXCITED_ID)
                .contains("250.000 euros"));
        for (String language : new String[]{"de", "fr", "it", "zh"}) {
            for (String presetId : PRESET_IDS) {
                assertFalse(LocalizedRefinementPrompts.presetBody(language, presetId)
                        .contains("Ejemplo del registro"));
            }
        }
        for (String name : new String[]{
                "pp_style_formal", "pp_style_casual", "pp_style_very_casual",
                "pp_style_excited"}) {
            assertTrue(name + " lacks its example",
                    resourceString(name).contains("Example of the register:"));
        }
    }

    // The assembled built-in bodies (default + style clause, the
    // shape SettingsManager.builtInPromptBody builds) stay inside
    // the local stage's context bound, Excited included: a preset
    // whose body crossed it could never refine on device.

    @Test
    public void everyBuiltInPresetBodyFitsTheLocalContextBound() throws Exception {
        String base = resourceString("pp_default_prompt");
        for (String name : new String[]{
                "pp_style_formal", "pp_style_casual", "pp_style_very_casual",
                "pp_style_excited"}) {
            assertTrue(name + " body over the local context bound",
                    NeuroSymbolicHarness.promptBodyFitsLocalContext(
                            base + "\n\n" + resourceString(name)));
        }
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) return count;
            count++;
            from = idx + needle.length();
        }
    }

    /** Reads one shipped prompt string from the base values file, with
     *  the XML escapes resolved the way the runtime resolves them. */
    private static String resourceString(String name) throws Exception {
        String xml = new String(Files.readAllBytes(
                new File("src/main/res/values/strings.xml").toPath()), StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile(
                "<string name=\"" + name + "\"[^>]*>(.*?)</string>", Pattern.DOTALL)
                .matcher(xml);
        assertTrue("resource not found: " + name, matcher.find());
        return matcher.group(1)
                .replace("\\n", "\n")
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
    }
}
