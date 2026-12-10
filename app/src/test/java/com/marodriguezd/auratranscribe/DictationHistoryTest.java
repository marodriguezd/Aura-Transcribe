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
