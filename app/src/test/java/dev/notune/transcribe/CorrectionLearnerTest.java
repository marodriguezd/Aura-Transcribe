package dev.notune.transcribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM unit tests for {@link CorrectionLearner} and
 * {@link CorrectionLearner.ObservationWindow}.
 */
public class CorrectionLearnerTest {

    private File filesDir;
    private CorrectionLearner learner;

    @Before
    public void setUp() throws IOException {
        filesDir = Files.createTempDirectory("correction-learner").toFile();
        learner = new CorrectionLearner(filesDir);
    }

    @After
    public void tearDown() {
        deleteRecursively(filesDir);
    }

    @Test
    public void phoneticAndTypoCorrectionsPromoteOnSecondOccurrence() {
        // 1st occurrence: "nemotrón" -> "Nemotron"
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("Nemotron"));
        assertFalse("custom_words must remain untouched after 1st occurrence",
                new File(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE).exists());

        // 2nd occurrence: promotes to custom_words and removes from candidates
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("usando nemotrón en Android", "usando Nemotron en Android"));
        assertFalse(learner.loadCandidates().containsKey("Nemotron"));
        assertEquals("Nemotron",
                MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, ""));

        // Second term ("quén" -> "Qwen") appends on a new line matching CustomWordsActivity format
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("modelo quén rápido", "modelo Qwen rápido"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("Qwen"));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("probando quén ahora", "probando Qwen ahora"));
        assertFalse(learner.loadCandidates().containsKey("Qwen"));
        assertEquals("Nemotron\nQwen",
                MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, ""));
    }

    @Test
    public void casingOnlyFixIsDetectedAndPromoted() {
        assertEquals("Antigravity",
                CorrectionLearner.extractSingleWordCorrection(
                        "using antigravity today", "using Antigravity today"));

        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("using antigravity today", "using Antigravity today"));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("open antigravity now", "open Antigravity now"));
        assertEquals("Antigravity",
                MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, ""));
    }

    @Test
    public void surroundingUnchangedContextIsolatesSingleModifiedWord() {
        String extracted = CorrectionLearner.extractSingleWordCorrection(
                "probando nemotrón hoy",
                "Hola equipo, estoy probando Nemotron hoy en producción.");
        assertEquals("Nemotron", extracted);

        // If the original span is untouched inside surrounding text, ignore.
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "probando nemotrón hoy",
                "Hola equipo, estoy probando nemotrón hoy en producción."));
    }

    @Test
    public void rejectsMultiWordRewritesDeletionsNumbersEmailsUrlsAndShortWords() {
        // Multi-word rewrite
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "hello world today", "goodbye planet today"));
        // Sentence deletion
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "hello brave world", "hello world"));
        // Pure numbers
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "version 1234 ready", "version 1235 ready"));
        // Email
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "contact user@example.org", "contact user@example.com"));
        // URL
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "open https://example.org", "open https://example.com"));
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "visit www.example.org", "visit www.example.com"));
        // Short word (< 3 chars)
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "go to ax now", "go to ok now"));
        // Unrelated word swap (zero overlap)
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "the cat slept", "the dog slept"));
        // Identical text
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "same text", "same text"));
    }

    @Test
    public void exactExistingWordIsNotDuplicatedWhileCasingUpgradeIsLearnable() throws IOException {
        Files.write(new File(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE).toPath(),
                "# comment\nNemotron\nqwen".getBytes(StandardCharsets.UTF_8));

        // Exact match already in custom_words -> ignored, not duplicated.
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy"));
        assertTrue(learner.loadCandidates().isEmpty());

        // Casing upgrade ("qwen" exists, "Qwen" does not) -> learnable!
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("usando qwen hoy", "usando Qwen hoy"));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("probando qwen ahora", "probando Qwen ahora"));
        assertEquals("# comment\nNemotron\nqwen\nQwen",
                MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, ""));
    }

    @Test
    public void candidateStoreEnforces200EntryCapDroppingOldest() {
        for (int i = 0; i < CorrectionLearner.MAX_CANDIDATES + 25; i++) {
            String oldWord = "word" + i + "x";
            String newWord = "Word" + i + "x";
            assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                    learner.recordObservation("say " + oldWord + " now", "say " + newWord + " now"));
        }
        Map<String, Integer> candidates = learner.loadCandidates();
        assertEquals(CorrectionLearner.MAX_CANDIDATES, candidates.size());
        assertFalse("oldest entry should have been evicted", candidates.containsKey("Word0x"));
        assertFalse("25th oldest entry should have been evicted", candidates.containsKey("Word24x"));
        assertTrue("26th entry should still be retained", candidates.containsKey("Word25x"));
        assertTrue("newest entry should be retained",
                candidates.containsKey("Word" + (CorrectionLearner.MAX_CANDIDATES + 24) + "x"));
    }

    @Test
    public void removeCandidateClearsPendingCount() {
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("Nemotron"));

        assertTrue(learner.removeCandidate("Nemotron"));
        assertFalse(learner.loadCandidates().containsKey("Nemotron"));
        assertFalse(learner.removeCandidate("Nemotron"));
    }

    @Test
    public void observationWindowEnforcesTimeoutAndDebounceWithoutIntermediatePollution() {
        long t0 = 1_000L;
        CorrectionLearner.ObservationWindow window =
                new CorrectionLearner.ObservationWindow("probando nemotrón hoy", "com.example.app", t0);

        // Intermediate keystrokes within the 10 s window only update latestObserved.
        assertTrue(window.onEdit("probando nemotró hoy", t0 + 1_000L));
        assertFalse("debounce has not elapsed yet", window.isDebounceElapsed(t0 + 2_000L));
        assertTrue(window.onEdit("probando Nemotr hoy", t0 + 2_000L));
        assertTrue(window.onEdit("probando Nemotron hoy", t0 + 3_000L));
        assertFalse("debounce reset at t0+3000", window.isDebounceElapsed(t0 + 5_499L));
        assertTrue("debounce elapses after 2500 ms", window.isDebounceElapsed(t0 + 5_500L));

        // Consume once -> evaluates ONLY the final debounced text, never intermediate typos.
        String observed = window.consumeForEvaluation();
        assertEquals("probando Nemotron hoy", observed);
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation(window.getOriginalInserted(), observed));
        assertEquals(1, learner.loadCandidates().size());
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("Nemotron"));
        assertNull("second consume must return null", window.consumeForEvaluation());

        // Edits arriving after 10_000 ms are ignored completely.
        CorrectionLearner.ObservationWindow expiredWindow =
                new CorrectionLearner.ObservationWindow("usando quén hoy", "com.example.app", t0);
        assertFalse(expiredWindow.onEdit("usando Qwen hoy",
                t0 + CorrectionLearner.OBSERVATION_WINDOW_MS + 1L));
        assertTrue(expiredWindow.isExpired(t0 + CorrectionLearner.OBSERVATION_WINDOW_MS + 1L));
        assertNull(expiredWindow.consumeForEvaluation());
    }

    @Test
    public void toStringNeverLeaksUserWords() {
        CorrectionLearner.ObservationWindow window =
                new CorrectionLearner.ObservationWindow("secret_token_xyz", "com.example.app", 0L);
        window.onEdit("Secret_Token_XYZ", 500L);
        assertFalse(window.toString().contains("secret_token_xyz"));
        assertFalse(window.toString().contains("Secret_Token_XYZ"));
        assertFalse(learner.toString().contains("secret_token_xyz"));
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
