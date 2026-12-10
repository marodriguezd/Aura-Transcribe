package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NotesStoreTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("notes").toFile();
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
        NotesStore.record(dir, "first note", 1_000L);
        NotesStore.record(dir, "second note", 2_000L);

        List<NotesStore.Entry> entries = NotesStore.load(dir);
        assertEquals(2, entries.size());
        assertEquals("second note", entries.get(0).text);
        assertEquals(2_000L, entries.get(0).timestampMillis);
        assertEquals("first note", entries.get(1).text);
        assertEquals(1_000L, entries.get(1).timestampMillis);
    }

    @Test
    public void blankAndNullTextsAreIgnored() {
        NotesStore.record(dir, null, 1_000L);
        NotesStore.record(dir, "", 2_000L);
        NotesStore.record(dir, "   ", 3_000L);
        assertTrue(NotesStore.load(dir).isEmpty());
    }

    @Test
    public void multilineTextSurvivesTheRoundTrip() {
        NotesStore.record(dir, "line one\nline two\twith a tab", 1_000L);
        List<NotesStore.Entry> entries = NotesStore.load(dir);
        assertEquals(1, entries.size());
        assertEquals("line one\nline two\twith a tab", entries.get(0).text);
    }

    @Test
    public void recordCapsAtMaxEntriesKeepingTheNewest() {
        int total = NotesStore.MAX_ENTRIES + 10;
        for (int i = 0; i < total; i++) {
            NotesStore.record(dir, "note " + i, 1_000L + i);
        }
        List<NotesStore.Entry> entries = NotesStore.load(dir);
        assertEquals(NotesStore.MAX_ENTRIES, entries.size());
        assertEquals("note " + (total - 1), entries.get(0).text);
        assertEquals("note 10", entries.get(entries.size() - 1).text);
    }

    @Test
    public void updateReplacesTextKeepingTimestampAndPosition() {
        NotesStore.record(dir, "older", 1_000L);
        NotesStore.record(dir, "newer", 2_000L);

        List<NotesStore.Entry> entries = NotesStore.update(dir, 1_000L, "older, edited");
        assertEquals(2, entries.size());
        assertEquals("newer", entries.get(0).text);
        assertEquals("older, edited", entries.get(1).text);
        assertEquals(1_000L, entries.get(1).timestampMillis);
        assertEquals("older, edited", NotesStore.load(dir).get(1).text);
    }

    @Test
    public void updateWithBlankTextOrUnknownTimestampChangesNothing() {
        NotesStore.record(dir, "keep me", 1_000L);
        assertEquals("keep me", NotesStore.update(dir, 1_000L, "  ").get(0).text);
        assertEquals("keep me", NotesStore.update(dir, 9_999L, "other").get(0).text);
        assertEquals(1, NotesStore.load(dir).size());
    }

    @Test
    public void deleteRemovesOnlyTheMatchingNote() {
        NotesStore.record(dir, "one", 1_000L);
        NotesStore.record(dir, "two", 2_000L);

        List<NotesStore.Entry> entries = NotesStore.delete(dir, 1_000L);
        assertEquals(1, entries.size());
        assertEquals("two", entries.get(0).text);
        assertEquals(1, NotesStore.load(dir).size());
        assertEquals(1, NotesStore.delete(dir, 9_999L).size());
    }

    @Test
    public void malformedLinesAreSkippedOnLoad() throws IOException {
        NotesStore.record(dir, "good", 1_000L);
        File file = new File(dir, NotesStore.FILE_NAME);
        String raw = new String(Files.readAllBytes(file.toPath()), "UTF-8");
        Files.write(file.toPath(), ("garbage line\n123\tnot-base64!!\n" + raw).getBytes("UTF-8"));
        List<NotesStore.Entry> entries = NotesStore.load(dir);
        assertEquals(1, entries.size());
        assertEquals("good", entries.get(0).text);
    }
}
