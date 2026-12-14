package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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

    private String customWords() {
        return MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, "");
    }

    private String originsFile() {
        return MarkerFileHelper.readStringFromFile(filesDir, CorrectionLearner.ORIGINS_FILE, "");
    }

    private void assertPromotesOnSecondOccurrence(String heard, String fixed) {
        String key = CorrectionLearner.pairCandidateKey(heard, fixed);
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("probando " + heard + " hoy", "probando " + fixed + " hoy"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get(key));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("usando " + heard + " ahora", "usando " + fixed + " ahora"));
        assertFalse(learner.loadCandidates().containsKey(key));
    }

    @Test
    public void phoneticAndTypoCorrectionsPromoteAndAppendInCustomWordsFormat() {
        assertPromotesOnSecondOccurrence("nemotrón", "Nemotron");
        assertEquals("nemotrón => Nemotron", customWords());

        assertPromotesOnSecondOccurrence("quén", "Qwen");
        assertEquals("nemotrón => Nemotron\nquén => Qwen", customWords());
    }

    @Test
    public void extractCorrectionPairReturnsBothForms() {
        String[] pair = CorrectionLearner.extractCorrectionPair(
                "probando nemotrón hoy", "probando Nemotron hoy");
        assertEquals("nemotrón", pair[0]);
        assertEquals("Nemotron", pair[1]);
        assertNull(CorrectionLearner.extractCorrectionPair(
                "the cat slept", "the dog slept"));
        assertNull(CorrectionLearner.extractCorrectionPair(null, "anything"));
    }

    @Test
    public void pairCandidateKeysAreValidatedAndCanonicalized() throws IOException {
        Files.write(new File(filesDir, CorrectionLearner.CANDIDATES_FILE).toPath(),
                ("madriz=>Madrid=1\n"
                        + "broken => =3\n"
                        + "=> Madrid=2\n"
                        + "Nemotron=1\n").getBytes(StandardCharsets.UTF_8));
        Map<String, Integer> candidates = learner.loadCandidates();
        assertEquals(2, candidates.size());
        assertEquals(Integer.valueOf(1), candidates.get("madriz => Madrid"));
        assertEquals(Integer.valueOf(1), candidates.get("Nemotron"));
        assertTrue(CorrectionLearner.isValidPairCandidateKey("madriz => Madrid"));
        assertFalse(CorrectionLearner.isValidPairCandidateKey("Madrid"));
        assertFalse(CorrectionLearner.isValidPairCandidateKey("madriz => "));
    }

    @Test
    public void legacyWordCandidatesStillPromoteAsBareWords() throws IOException {
        Files.write(new File(filesDir, CorrectionLearner.CANDIDATES_FILE).toPath(),
                "Nemotron=1".getBytes(StandardCharsets.UTF_8));
        assertTrue(learner.promoteCandidate("Nemotron"));
        assertEquals("Nemotron", customWords());
    }

    @Test
    public void pairAlreadyInTheDictionaryTeachesNothing() throws IOException {
        Files.write(new File(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE).toPath(),
                "madriz => Madrid".getBytes(StandardCharsets.UTF_8));
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("vives en madriz ya", "vives en Madrid ya"));
        assertTrue(learner.loadCandidates().isEmpty());
    }

    @Test
    public void casingOnlyFixIsLearnable() {
        assertEquals("Antigravity", CorrectionLearner.extractSingleWordCorrection(
                "using antigravity today", "using Antigravity today"));
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("using antigravity today", "using Antigravity today"));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("open antigravity now", "open Antigravity now"));
        assertEquals("antigravity => Antigravity", customWords());
    }

    @Test
    public void surroundingContextIsolatesOneChangedWordOrIgnoresAnUntouchedSpan() {
        assertEquals("Nemotron", CorrectionLearner.extractSingleWordCorrection(
                "probando nemotrón hoy",
                "Hola equipo, estoy probando Nemotron hoy en producción."));
        assertNull(CorrectionLearner.extractSingleWordCorrection(
                "probando nemotrón hoy",
                "Hola equipo, estoy probando nemotrón hoy en producción."));
    }

    @Test
    public void rejectsRewritesDeletionsNumbersContactsAndUnrelatedSwaps() {
        String[][] rejected = {
                {"hello world today", "goodbye planet today"},
                {"hello brave world", "hello world"},
                {"version 1234 ready", "version 1235 ready"},
                {"contact user@example.org", "contact user@example.com"},
                {"open https://example.org", "open https://example.com"},
                {"visit www.example.org", "visit www.example.com"},
                {"go to ax now", "go to ok now"},
                {"the cat slept", "the dog slept"},
                {"same text", "same text"},
        };
        for (String[] pair : rejected) {
            assertNull(pair[0] + " -> " + pair[1],
                    CorrectionLearner.extractSingleWordCorrection(pair[0], pair[1]));
        }
    }

    @Test
    public void wordsAlreadyInTheDictionaryAreNotDuplicatedButCasingUpgradesAre() throws IOException {
        Files.write(new File(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE).toPath(),
                "# comment\nNemotron\nqwen".getBytes(StandardCharsets.UTF_8));

        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy"));
        assertTrue(learner.loadCandidates().isEmpty());

        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("usando qwen hoy", "usando Qwen hoy"));
        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("probando qwen ahora", "probando Qwen ahora"));
        assertEquals("# comment\nNemotron\nqwen\nqwen => Qwen", customWords());
    }

    @Test
    public void candidateStoreKeepsOnlyTheNewestTwoHundredEntries() {
        int total = CorrectionLearner.MAX_CANDIDATES + 25;
        for (int i = 0; i < total; i++) {
            assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                    learner.recordObservation("say word" + i + "x now", "say Word" + i + "x now"));
        }
        Map<String, Integer> candidates = learner.loadCandidates();
        assertEquals(CorrectionLearner.MAX_CANDIDATES, candidates.size());
        assertFalse(candidates.containsKey("word0x => Word0x"));
        assertFalse(candidates.containsKey("word24x => Word24x"));
        assertTrue(candidates.containsKey("word25x => Word25x"));
        assertTrue(candidates.containsKey("word" + (total - 1) + "x => Word" + (total - 1) + "x"));
    }

    @Test
    public void parseCustomWordsKeepsPairLinesAsSingleEntries() {
        java.util.Set<String> entries = CorrectionLearner.parseCustomWords(
                "# comment\nMadrid\nmadriz => Madrid\nNew York");
        assertEquals(3, entries.size());
        assertTrue(entries.contains("madriz => Madrid"));
        assertTrue(entries.contains("Madrid"));
        assertTrue(entries.contains("New York"));
    }

    @Test
    public void parsePairSplitsValidPairsAndRejectsBrokenOnes() {
        String[] pair = CorrectionLearner.parsePair("madriz => Madrid");
        assertEquals("madriz", pair[0]);
        assertEquals("Madrid", pair[1]);

        String[] tight = CorrectionLearner.parsePair("nueva york=>New York");
        assertEquals("nueva york", tight[0]);
        assertEquals("New York", tight[1]);

        assertTrue(CorrectionLearner.isPairLine("madriz => Madrid"));
        assertNull(CorrectionLearner.parsePair("Madrid"));
        assertNull(CorrectionLearner.parsePair("=> Madrid"));
        assertNull(CorrectionLearner.parsePair("madriz =>"));
        assertNull(CorrectionLearner.parsePair("=>"));
        assertNull(CorrectionLearner.parsePair("# madriz => Madrid"));
        assertNull(CorrectionLearner.parsePair(null));
        assertFalse(CorrectionLearner.isPairLine("Madrid"));
    }

    @Test
    public void promoteCandidateAddsTheWordAndClearsTheCandidate() {
        learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy");
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("nemotrón => Nemotron"));

        assertTrue(learner.promoteCandidate("nemotrón => Nemotron"));
        assertEquals("nemotrón => Nemotron", customWords());
        assertFalse(learner.loadCandidates().containsKey("nemotrón => Nemotron"));

        assertFalse(learner.promoteCandidate("nemotrón => Nemotron"));
        assertFalse(learner.promoteCandidate("NeverSeen"));
    }

    @Test
    public void removeCandidateClearsThePendingCountOnce() {
        learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy");
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("nemotrón => Nemotron"));
        assertTrue(learner.removeCandidate("nemotrón => Nemotron"));
        assertFalse(learner.loadCandidates().containsKey("nemotrón => Nemotron"));
        assertFalse(learner.removeCandidate("nemotrón => Nemotron"));
    }

    @Test
    public void observationWindowDebouncesIntermediateKeystrokesAndEvaluatesOnlyTheFinalText() {
        long t0 = 1_000L;
        CorrectionLearner.ObservationWindow window =
                new CorrectionLearner.ObservationWindow("probando nemotrón hoy", "com.example.app", t0);

        assertTrue(window.onEdit("probando nemotró hoy", t0 + 1_000L));
        assertFalse(window.isDebounceElapsed(t0 + 2_000L));
        assertTrue(window.onEdit("probando Nemotr hoy", t0 + 2_000L));
        assertTrue(window.onEdit("probando Nemotron hoy", t0 + 3_000L));
        assertFalse(window.isDebounceElapsed(t0 + 5_499L));
        assertTrue(window.isDebounceElapsed(t0 + 5_500L));

        String observed = window.consumeForEvaluation();
        assertEquals("probando Nemotron hoy", observed);
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation(window.getOriginalInserted(), observed));
        assertEquals(1, learner.loadCandidates().size());
        assertNull(window.consumeForEvaluation());

        CorrectionLearner.ObservationWindow expired =
                new CorrectionLearner.ObservationWindow("usando quén hoy", "com.example.app", t0);
        assertFalse(expired.onEdit("usando Qwen hoy", t0 + CorrectionLearner.OBSERVATION_WINDOW_MS + 1L));
        assertTrue(expired.isExpired(t0 + CorrectionLearner.OBSERVATION_WINDOW_MS + 1L));
        assertNull(expired.consumeForEvaluation());
    }

    @Test
    public void promotionRecordsTheLearnedOriginBesideAnUntouchedDictionary() throws Exception {
        assertTrue(learner.loadLearnedOrigins().isEmpty());

        learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy");
        assertTrue(learner.loadLearnedOrigins().isEmpty());
        learner.recordObservation("otro nemotrón aquí", "otro Nemotron aquí");

        assertEquals(Collections.singleton("nemotrón => Nemotron"),
                learner.loadLearnedOrigins());
        // The dictionary file itself carries no annotation: the Rust
        // corrector reads it exactly as before.
        assertEquals("nemotrón => Nemotron", customWords());
        assertEquals("nemotrón => Nemotron", originsFile());
    }

    @Test
    public void acceptingACandidateRecordsItsOriginButAHandWordKeepsNone() {
        learner.recordObservation("usa antigravity ya", "usa Antigravity ya");
        assertTrue(learner.promoteCandidate("antigravity => Antigravity"));
        assertEquals(Collections.singleton("antigravity => Antigravity"),
                learner.loadLearnedOrigins());

        // A candidate whose word is already in the dictionary by hand
        // (as a bare word) teaches nothing more when observed again.
        learner.recordObservation("prueba qwen ahora", "prueba Qwen ahora");
        MarkerFileHelper.writeStringToFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE, "Qwen");
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("otro qwen aquí", "otro Qwen aquí"));
        assertEquals(Collections.singleton("antigravity => Antigravity"),
                learner.loadLearnedOrigins());
    }

    @Test
    public void acceptingACandidateAlreadyTypedByHandRecordsNoOrigin() {
        learner.recordObservation("prueba qwen ahora", "prueba Qwen ahora");
        // The user typed the very same pair into the dictionary by hand
        // before accepting the candidate.
        MarkerFileHelper.writeStringToFile(filesDir, CorrectionLearner.CUSTOM_WORDS_FILE,
                "qwen => Qwen");
        assertTrue(learner.promoteCandidate("qwen => Qwen"));
        assertTrue(learner.loadLearnedOrigins().isEmpty());
    }

    @Test
    public void learnedOriginsCanBeForgottenWhenTheWordLeaves() {
        learner.recordObservation("probando nemotrón hoy", "probando Nemotron hoy");
        learner.recordObservation("otro nemotrón aquí", "otro Nemotron aquí");
        assertEquals(1, learner.forgetLearnedOrigins(
                Collections.singletonList("nemotrón => Nemotron")));
        assertTrue(learner.loadLearnedOrigins().isEmpty());
        assertEquals(0, learner.forgetLearnedOrigins(
                Collections.singletonList("nemotrón => Nemotron")));
    }

    @Test
    public void multiWordFoldCorrectionRecordsAndPromotesEveryPair() {
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("dictando en nueva york hoy",
                        "dictando en Nueva York hoy"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("nueva => Nueva"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("york => York"));

        assertEquals(CorrectionLearner.Outcome.PROMOTED,
                learner.recordObservation("viajo a nueva york mañana",
                        "viajo a Nueva York mañana"));
        assertEquals("nueva => Nueva\nyork => York", customWords());
        assertTrue(learner.loadCandidates().isEmpty());
    }

    @Test
    public void multiWordEditsThatRewriteAnyWordStayUnlearnable() {
        // One fold fix plus a real rewrite: the whole edit is rejected.
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("the big cat slept", "The big dog slept"));
        // Two genuine word swaps.
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("hello brave world", "goodbye quiet world"));
        // Four fold fixes exceed the multi-word cap.
        assertEquals(CorrectionLearner.Outcome.IGNORED,
                learner.recordObservation("uno dos tres cuatro", "Uno Dos Tres Cuatro"));
        assertTrue(learner.loadCandidates().isEmpty());
        assertEquals(2, CorrectionLearner.extractCorrectionPairs(
                "hola nemotron", "Hola Nemotron").size());
        assertTrue(CorrectionLearner.extractCorrectionPairs(
                "the big cat", "The big dog").isEmpty());
    }

    @Test
    public void theSamePairTwiceInOneTextCountsAsOneSighting() {
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation("york york", "York York"));
        assertEquals(Integer.valueOf(1), learner.loadCandidates().get("york => York"));
    }

    @Test
    public void extendedWindowAcceptsLateEditsAndSlidesWithEachEdit() {
        long t0 = 1_000L;
        CorrectionLearner.ObservationWindow sliding =
                new CorrectionLearner.ObservationWindow("probando nemotrón hoy",
                        "com.example.app", t0,
                        CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true);
        // A first correction long after the default window has closed.
        assertTrue(sliding.onEdit("probando Nemotr hoy", t0 + 25_000L));
        // The deadline slid with that edit: 50 s after the insertion is
        // still inside, because it is 25 s after the last edit.
        assertTrue(sliding.onEdit("probando Nemotron hoy", t0 + 50_000L));
        assertFalse(sliding.isExpired(t0 + 79_999L));
        assertTrue(sliding.isExpired(t0 + 80_001L));
        assertFalse(sliding.onEdit("probando Nemotron hoy", t0 + 80_001L));

        CorrectionLearner.ObservationWindow fixed =
                new CorrectionLearner.ObservationWindow("probando nemotrón hoy",
                        "com.example.app", t0,
                        CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, false);
        assertTrue(fixed.onEdit("probando Nemotr hoy", t0 + 25_000L));
        assertFalse(fixed.onEdit("probando Nemotron hoy", t0 + 31_000L));
        assertTrue(fixed.isExpired(t0 + 31_000L));
    }

    @Test
    public void sessionAnchoredWindowAcceptsAFirstEditLongAfterInsertion() {
        long t0 = 1_000L;
        CorrectionLearner.ObservationWindow anchored =
                new CorrectionLearner.ObservationWindow("me gusta el mondongo con salami",
                        "com.example.app", t0,
                        CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true, true);
        // Ten minutes at the field: the session, not the clock, bounds
        // the observation, so the window is still open.
        assertFalse(anchored.isExpired(t0 + 600_000L));
        assertTrue(anchored.onEdit("me gusta el mondongo con SALAMY", t0 + 600_000L));
        String observed = anchored.consumeForEvaluation();
        assertEquals("me gusta el mondongo con SALAMY", observed);
        assertEquals(CorrectionLearner.Outcome.RECORDED_CANDIDATE,
                learner.recordObservation(anchored.getOriginalInserted(), observed));
        assertEquals(Integer.valueOf(1),
                learner.loadCandidates().get("salami => SALAMY"));

        // The same late first edit is exactly what the clock-anchored
        // accessibility window drops: its deadline ran from insertion.
        CorrectionLearner.ObservationWindow clockAnchored =
                new CorrectionLearner.ObservationWindow("me gusta el mondongo con salami",
                        "com.example.app", t0,
                        CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true);
        assertFalse(clockAnchored.onEdit("me gusta el mondongo con SALAMY", t0 + 31_000L));
        assertNull(clockAnchored.consumeForEvaluation());
    }

    @Test
    public void sessionAnchoredWindowStillSlidesClosedAfterTheFirstEdit() {
        long t0 = 1_000L;
        CorrectionLearner.ObservationWindow anchored =
                new CorrectionLearner.ObservationWindow("probando nemotrón hoy",
                        "com.example.app", t0,
                        CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true, true);
        assertTrue(anchored.onEdit("probando Nemotr hoy", t0 + 300_000L));
        // The slide is alive once an edit exists: an edit inside the
        // post-edit span counts, one past it closes the window.
        assertTrue(anchored.onEdit("probando Nemotron hoy", t0 + 325_000L));
        assertFalse(anchored.isExpired(t0 + 354_999L));
        assertTrue(anchored.isExpired(t0 + 355_001L));
        assertFalse(anchored.onEdit("probando Nemotron hoy", t0 + 355_001L));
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
