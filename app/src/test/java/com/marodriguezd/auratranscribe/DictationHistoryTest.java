package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DictationHistoryTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("history").toFile();
    }

    @After
    public void tearDown() {
        deleteRecursively(dir);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    @Test
    public void recordPrependsNewestFirstAndRoundTripsThroughLoad() {
        DictationHistory.record(dir, "first dictation", 1_000L);
        DictationHistory.record(dir, "second one", 2_000L);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertEquals("second one", entries.get(0).text);
        assertEquals(2_000L, entries.get(0).timestampMillis);
        assertEquals("first dictation", entries.get(1).text);
        assertEquals(1_000L, entries.get(1).timestampMillis);
    }

    @Test
    public void blankAndNullTextsAreIgnored() {
        DictationHistory.record(dir, null, 1_000L);
        DictationHistory.record(dir, "", 2_000L);
        DictationHistory.record(dir, "   ", 3_000L);
        assertTrue(DictationHistory.load(dir).isEmpty());
    }

    @Test
    public void recordCapsAtMaxEntriesKeepingTheNewest() {
        int total = DictationHistory.MAX_ENTRIES + 10;
        for (int i = 0; i < total; i++) {
            DictationHistory.record(dir, "entry " + i, 1_000L + i);
        }

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(DictationHistory.MAX_ENTRIES, entries.size());
        assertEquals("entry " + (total - 1), entries.get(0).text);
        assertEquals("entry 10", entries.get(entries.size() - 1).text);
    }

    @Test
    public void recordTruncatesOverlongTexts() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DictationHistory.MAX_TEXT_CHARS + 500; i++) sb.append('a');
        DictationHistory.record(dir, sb.toString(), 1_000L);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals(DictationHistory.MAX_TEXT_CHARS, entries.get(0).text.length());
    }

    @Test
    public void loadSkipsMalformedLines() {
        String valid = "1000\t" + java.util.Base64.getEncoder().encodeToString(
                "kept".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        MarkerFileHelper.writeStringToFile(dir, DictationHistory.FILE_NAME,
                "not-a-timestamp\tAAAA\n" + valid + "\nno-tab-here\n2000\t!!!\n");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals("kept", entries.get(0).text);
    }

    @Test
    public void concurrentRecordsLoseNoEntries() throws Exception {
        int threads = 8;
        int perThread = 5;
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int threadIndex = t;
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                for (int i = 0; i < perThread; i++) {
                    long stamp = 1_000_000L + threadIndex * 1_000L + i;
                    DictationHistory.record(dir, "t" + threadIndex + "-" + i, stamp);
                }
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join(30_000);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(threads * perThread, entries.size());
        Set<String> texts = new HashSet<>();
        for (DictationHistory.Entry entry : entries) texts.add(entry.text);
        for (int t = 0; t < threads; t++) {
            for (int i = 0; i < perThread; i++) {
                assertTrue("missing entry t" + t + "-" + i, texts.contains("t" + t + "-" + i));
            }
        }
        // Newest first: the largest timestamp leads the list.
        assertEquals(1_000_000L + 7_000L + (perThread - 1), entries.get(0).timestampMillis);
    }

    @Test
    public void oldFormatLinesLoadWithUnknownSurfaceAndDuration() {
        // Files written before the optional fields existed: two fields only.
        String first = "1000\t" + java.util.Base64.getEncoder().encodeToString(
                "legacy one".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String second = "2000\t" + java.util.Base64.getEncoder().encodeToString(
                "legacy two".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        MarkerFileHelper.writeStringToFile(dir, DictationHistory.FILE_NAME,
                second + "\n" + first + "\n");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertEquals("legacy two", entries.get(0).text);
        assertNull(entries.get(0).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(0).durationMs);
        assertEquals("legacy one", entries.get(1).text);
        assertNull(entries.get(1).surface);
    }

    @Test
    public void surfaceAndDurationRoundTripThroughTheFile() {
        DictationHistory.record(dir, "from the bubble", 5_000L,
                DictationHistory.SURFACE_BUBBLE, 12_500L);
        DictationHistory.record(dir, "from a file", 6_000L,
                DictationHistory.SURFACE_FILE, DictationHistory.UNKNOWN_DURATION_MS);
        DictationHistory.record(dir, "no fields", 7_000L);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(3, entries.size());
        assertNull(entries.get(0).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(0).durationMs);
        assertEquals(DictationHistory.SURFACE_FILE, entries.get(1).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(1).durationMs);
        assertEquals(DictationHistory.SURFACE_BUBBLE, entries.get(2).surface);
        assertEquals(12_500L, entries.get(2).durationMs);
    }

    @Test
    public void legacyEntriesSurviveRecordingANewEntry() {
        String legacy = "1000\t" + java.util.Base64.getEncoder().encodeToString(
                "written by the old app".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        MarkerFileHelper.writeStringToFile(dir, DictationHistory.FILE_NAME, legacy + "\n");

        DictationHistory.record(dir, "fresh dictation", 2_000L,
                DictationHistory.SURFACE_POPUP, 3_000L);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertEquals("fresh dictation", entries.get(0).text);
        assertEquals(DictationHistory.SURFACE_POPUP, entries.get(0).surface);
        assertEquals("written by the old app", entries.get(1).text);
        assertNull(entries.get(1).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(1).durationMs);
    }

    @Test
    public void searchFiltersCaseInsensitivelyAndBlankReturnsAll() {
        List<DictationHistory.Entry> entries = new ArrayList<>();
        entries.add(new DictationHistory.Entry(3_000L, "Buy MILK tomorrow"));
        entries.add(new DictationHistory.Entry(2_000L, "Call the dentist"));
        entries.add(new DictationHistory.Entry(1_000L, "milkshake recipe"));

        List<DictationHistory.Entry> milk = DictationHistory.search(entries, "milk");
        assertEquals(2, milk.size());
        assertEquals("Buy MILK tomorrow", milk.get(0).text);
        assertEquals("milkshake recipe", milk.get(1).text);

        assertEquals(3, DictationHistory.search(entries, "  ").size());
        assertEquals(3, DictationHistory.search(entries, null).size());
        assertTrue(DictationHistory.search(entries, "absent").isEmpty());
        assertTrue(DictationHistory.search(null, "milk").isEmpty());
    }

    @Test
    public void deleteEntryRemovesOnlyTheMatchingEntry() {
        DictationHistory.record(dir, "keep me", 1_000L);
        DictationHistory.record(dir, "delete me", 2_000L,
                DictationHistory.SURFACE_BUBBLE, 1_000L);
        DictationHistory.record(dir, "keep me too", 3_000L);

        List<DictationHistory.Entry> before = DictationHistory.load(dir);
        assertTrue(DictationHistory.deleteEntry(dir, before.get(1)));

        List<DictationHistory.Entry> after = DictationHistory.load(dir);
        assertEquals(2, after.size());
        assertEquals("keep me too", after.get(0).text);
        assertEquals("keep me", after.get(1).text);

        // Deleting a second time (or an unknown entry) removes nothing.
        assertFalse(DictationHistory.deleteEntry(dir, before.get(1)));
        assertFalse(DictationHistory.deleteEntry(dir,
                new DictationHistory.Entry(9_999L, "never stored")));
        assertEquals(2, DictationHistory.load(dir).size());
    }

    @Test
    public void rawTextRoundTripsThroughTheFile() {
        DictationHistory.record(dir, "polished final text", 5_000L,
                DictationHistory.SURFACE_BUBBLE, 12_500L, "raw engine text");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals("polished final text", entries.get(0).text);
        assertEquals("raw engine text", entries.get(0).rawText);
        assertTrue(entries.get(0).hasRawText());
        assertEquals(DictationHistory.SURFACE_BUBBLE, entries.get(0).surface);
        assertEquals(12_500L, entries.get(0).durationMs);
    }

    @Test
    public void rawTextRoundTripsWithoutSurfaceOrDuration() {
        // The writer keeps the middle slots positional (empty) so a raw
        // text with no surface and no duration still lands in field five.
        DictationHistory.record(dir, "final only fields after", 5_000L,
                null, DictationHistory.UNKNOWN_DURATION_MS, "the raw side");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertNull(entries.get(0).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(0).durationMs);
        assertEquals("the raw side", entries.get(0).rawText);
        assertTrue(entries.get(0).hasRawText());
    }

    @Test
    public void originalTextRoundTripsThroughTheFile() {
        // Piece M7: the original is what the recogniser heard before
        // any correction; the raw is what the engine delivered after
        // its stages; the entry keeps all three apart.
        DictationHistory.record(dir, "polished final text", 5_000L,
                DictationHistory.SURFACE_BUBBLE, 12_500L, "raw engine text",
                "original heard text");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals("polished final text", entries.get(0).text);
        assertEquals("raw engine text", entries.get(0).rawText);
        assertEquals("original heard text", entries.get(0).originalText);
        assertTrue(entries.get(0).hasOriginalText());
    }

    @Test
    public void originalTextRoundTripsWithoutRawSurfaceOrDuration() {
        // The writer keeps the middle slots positional (empty) so an
        // original with no surface, duration or raw still lands in
        // field six.
        DictationHistory.record(dir, "final only fields after", 5_000L,
                null, DictationHistory.UNKNOWN_DURATION_MS, null,
                "the original side");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertNull(entries.get(0).surface);
        assertEquals(DictationHistory.UNKNOWN_DURATION_MS, entries.get(0).durationMs);
        assertNull(entries.get(0).rawText);
        assertEquals("the original side", entries.get(0).originalText);
        assertTrue(entries.get(0).hasOriginalText());
    }

    @Test
    public void originalMatchingTheCorrectedTextIsNotStored() {
        // The baseline is the stored raw text: an original equal to it
        // means the correction stages changed nothing.
        DictationHistory.record(dir, "polished final text", 5_000L,
                DictationHistory.SURFACE_POPUP, 1_000L, "corrected text",
                "corrected text");
        // With no raw text stored, the baseline is the delivered text.
        DictationHistory.record(dir, "unchanged dictation", 6_000L,
                DictationHistory.SURFACE_POPUP, 1_000L, null,
                "unchanged dictation");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertNull(entries.get(0).originalText);
        assertFalse(entries.get(0).hasOriginalText());
        assertNull(entries.get(1).originalText);
        assertFalse(entries.get(1).hasOriginalText());
    }

    @Test
    public void substitutionsRoundTripThroughTheFile() {
        // Piece M7c: the encoded proximity pairs ride as the seventh
        // field, beside the original they were claimed from.
        String encoded = "kubernets\u0001Kubernetes";
        DictationHistory.record(dir, "uso Kubernetes a diario", 5_000L,
                DictationHistory.SURFACE_BUBBLE, 12_500L, "uso Kubernetes a diario",
                "uso kubernets a diario", encoded);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals(encoded, entries.get(0).substitutions);
        assertTrue(entries.get(0).hasSubstitutions());
        assertEquals("uso kubernets a diario", entries.get(0).originalText);
    }

    @Test
    public void substitutionsRoundTripWithoutEarlierOptionalFields() {
        // The writer keeps every middle slot positional (empty) so a
        // substitutions field with nothing before it still lands in
        // field seven.
        DictationHistory.record(dir, "final only fields after", 5_000L,
                null, DictationHistory.UNKNOWN_DURATION_MS, null, null,
                "oído\u0001escrito\u0002otro\u0001par");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertNull(entries.get(0).surface);
        assertNull(entries.get(0).rawText);
        assertNull(entries.get(0).originalText);
        assertEquals("oído\u0001escrito\u0002otro\u0001par", entries.get(0).substitutions);
        assertTrue(entries.get(0).hasSubstitutions());
    }

    @Test
    public void blankSubstitutionsAreNotStored() {
        DictationHistory.record(dir, "final one", 5_000L,
                DictationHistory.SURFACE_SERVICE, 1_000L, null, null, "   ");
        DictationHistory.record(dir, "final two", 6_000L,
                DictationHistory.SURFACE_SERVICE, 1_000L, null, null, null);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertNull(entries.get(0).substitutions);
        assertFalse(entries.get(0).hasSubstitutions());
        assertNull(entries.get(1).substitutions);
        assertFalse(entries.get(1).hasSubstitutions());
    }

    @Test
    public void failedEntriesRoundTripWithTheirState() {
        // Piece M7c-3: a failed transcription is an entry with no
        // text and the failed state — the one blank text the format
        // admits.
        List<DictationHistory.Entry> entries = DictationHistory.recordFailed(
                dir, 9_000L, DictationHistory.SURFACE_BUBBLE);
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).hasFailed());
        assertEquals("", entries.get(0).text);
        assertEquals(DictationHistory.SURFACE_BUBBLE, entries.get(0).surface);

        List<DictationHistory.Entry> loaded = DictationHistory.load(dir);
        assertEquals(1, loaded.size());
        assertTrue(loaded.get(0).hasFailed());
        assertEquals(9_000L, loaded.get(0).timestampMillis);
    }

    @Test
    public void blankTextWithoutTheFailedStateStaysRejected() {
        // An empty text field with no state is not an entry...
        MarkerFileHelper.writeStringToFile(dir, "dictation_history", "9000\t\tbubble");
        assertTrue(DictationHistory.load(dir).isEmpty());
        // ...and neither is one whose state says anything else.
        MarkerFileHelper.writeStringToFile(dir, "dictation_history",
                "9000\t\tbubble\t\t\t\t\tother");
        assertTrue(DictationHistory.load(dir).isEmpty());
    }

    @Test
    public void decodeSubstitutionsReadsTheEngineEncoding() {
        // Piece M7c: pairs joined by U+0002, heard U+0001 written.
        List<kotlin.Pair<String, String>> pairs = DictationHistory.decodeSubstitutions(
                "kubernets\u0001Kubernetes\u0002pica polla sí\u0001picapollas");
        assertEquals(2, pairs.size());
        assertEquals("kubernets", pairs.get(0).getFirst());
        assertEquals("Kubernetes", pairs.get(0).getSecond());
        assertEquals("pica polla sí", pairs.get(1).getFirst());
        assertEquals("picapollas", pairs.get(1).getSecond());

        // Malformed chunks are skipped; null and blank decode to none.
        assertEquals(1, DictationHistory.decodeSubstitutions(
                "sin separador\u0002bien\u0001formado").size());
        assertTrue(DictationHistory.decodeSubstitutions(null).isEmpty());
        assertTrue(DictationHistory.decodeSubstitutions("  ").isEmpty());
    }

    @Test
    public void rawMatchingTheDeliveredTextIsNotStored() {
        DictationHistory.record(dir, "unchanged dictation", 5_000L,
                DictationHistory.SURFACE_POPUP, 1_000L, "unchanged dictation");
        // Surrounding whitespace does not make a raw text distinct either.
        DictationHistory.record(dir, "also unchanged", 6_000L,
                DictationHistory.SURFACE_POPUP, 1_000L, "  also unchanged  ");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertNull(entries.get(0).rawText);
        assertFalse(entries.get(0).hasRawText());
        assertNull(entries.get(1).rawText);
        assertFalse(entries.get(1).hasRawText());
    }

    @Test
    public void blankAndNullRawTextsAreNotStored() {
        DictationHistory.record(dir, "final one", 5_000L,
                DictationHistory.SURFACE_SERVICE, 1_000L, "   ");
        DictationHistory.record(dir, "final two", 6_000L,
                DictationHistory.SURFACE_SERVICE, 1_000L, null);

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(2, entries.size());
        assertNull(entries.get(0).rawText);
        assertNull(entries.get(1).rawText);
    }

    @Test
    public void overlongRawTextIsTruncatedLikeTheFinalText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DictationHistory.MAX_TEXT_CHARS + 500; i++) sb.append('b');
        DictationHistory.record(dir, "short final", 5_000L,
                DictationHistory.SURFACE_BUBBLE, 1_000L, sb.toString());

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals(DictationHistory.MAX_TEXT_CHARS, entries.get(0).rawText.length());
    }

    @Test
    public void oldFormatLinesLoadWithNullRawText() {
        // Two-field (pre-surface) and four-field (pre-raw) lines both load
        // with no raw text, alongside a new five-field line.
        String twoField = "1000\t" + java.util.Base64.getEncoder().encodeToString(
                "oldest".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String fourField = "2000\t" + java.util.Base64.getEncoder().encodeToString(
                "middle".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                + "\tbubble\t4200";
        String fiveField = "3000\t" + java.util.Base64.getEncoder().encodeToString(
                "newest".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                + "\tpopup\t\t" + java.util.Base64.getEncoder().encodeToString(
                "newest raw".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        MarkerFileHelper.writeStringToFile(dir, DictationHistory.FILE_NAME,
                fiveField + "\n" + fourField + "\n" + twoField + "\n");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(3, entries.size());
        assertEquals("newest raw", entries.get(0).rawText);
        assertTrue(entries.get(0).hasRawText());
        assertNull(entries.get(1).rawText);
        assertFalse(entries.get(1).hasRawText());
        assertEquals(4_200L, entries.get(1).durationMs);
        assertNull(entries.get(2).rawText);
    }

    @Test
    public void corruptRawFieldKeepsTheEntryWithoutRawText() {
        String line = "1000\t" + java.util.Base64.getEncoder().encodeToString(
                "still kept".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                + "\tbubble\t100\t!!!not-base64!!!";
        MarkerFileHelper.writeStringToFile(dir, DictationHistory.FILE_NAME, line + "\n");

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(1, entries.size());
        assertEquals("still kept", entries.get(0).text);
        assertNull(entries.get(0).rawText);
        assertFalse(entries.get(0).hasRawText());
    }

    @Test
    public void rawEntriesSurvivePruningAtTheCap() {
        int total = DictationHistory.MAX_ENTRIES + 5;
        for (int i = 0; i < total; i++) {
            DictationHistory.record(dir, "final " + i, 1_000L + i,
                    DictationHistory.SURFACE_BUBBLE, 1_000L, "raw " + i);
        }

        List<DictationHistory.Entry> entries = DictationHistory.load(dir);
        assertEquals(DictationHistory.MAX_ENTRIES, entries.size());
        assertEquals("raw " + (total - 1), entries.get(0).rawText);
        assertEquals("raw 5", entries.get(entries.size() - 1).rawText);
    }

    @Test
    public void normalizeRawTextRules() {
        assertNull(DictationHistory.normalizeRawText(null, "final"));
        assertNull(DictationHistory.normalizeRawText("raw", null));
        assertNull(DictationHistory.normalizeRawText("   ", "final"));
        assertNull(DictationHistory.normalizeRawText("final", "final"));
        assertNull(DictationHistory.normalizeRawText("  final ", "final"));
        assertEquals("raw", DictationHistory.normalizeRawText("  raw  ", "final"));
        // An entry built by hand with a raw equal to its text has nothing
        // to compare either.
        assertFalse(new DictationHistory.Entry(1_000L, "same", null,
                DictationHistory.UNKNOWN_DURATION_MS, "same").hasRawText());
        assertTrue(new DictationHistory.Entry(1_000L, "final", null,
                DictationHistory.UNKNOWN_DURATION_MS, "raw").hasRawText());
    }

    @Test
    public void todayAndWordTotals() {
        long base = 1_700_000_000_000L;
        List<DictationHistory.Entry> entries = new ArrayList<>();
        entries.add(new DictationHistory.Entry(base, "one two three"));
        entries.add(new DictationHistory.Entry(base + 60_000L, "four"));
        entries.add(new DictationHistory.Entry(base + 2L * 24 * 60 * 60 * 1000, "other day words"));

        assertEquals(7, DictationHistory.totalWords(entries));
        assertEquals(2, DictationHistory.today(entries, base).size());
        assertEquals(3, DictationHistory.countWords("  spaced   out words "));
        assertEquals(0, DictationHistory.countWords(null));
        assertEquals(0, DictationHistory.totalWords(null));
        assertTrue(DictationHistory.today(null, base).isEmpty());
    }
}
