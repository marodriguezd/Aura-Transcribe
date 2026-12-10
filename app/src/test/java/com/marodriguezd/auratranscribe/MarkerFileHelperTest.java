package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MarkerFileHelperTest {

    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("marker").toFile();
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
    public void stringAndIntRoundTripsTrimOnReadAndFallBackToTheDefault() {
        MarkerFileHelper.writeStringToFile(dir, "text", "  hello  \n");
        assertEquals("hello", MarkerFileHelper.readStringFromFile(dir, "text", "fallback"));
        assertEquals("fallback", MarkerFileHelper.readStringFromFile(dir, "absent", "fallback"));

        MarkerFileHelper.writeIntToFile(dir, "count", -7);
        assertEquals(-7, MarkerFileHelper.readIntFromFile(dir, "count", 0));
        assertEquals(99, MarkerFileHelper.readIntFromFile(dir, "absent", 99));

        MarkerFileHelper.writeStringToFile(dir, "garbage", "not-a-number");
        assertEquals(99, MarkerFileHelper.readIntFromFile(dir, "garbage", 99));
    }

    @Test
    public void emptyValueDeletesTheMarkerAndOverwritesReplaceContent() {
        MarkerFileHelper.writeStringToFile(dir, "marker", "old");
        assertTrue(new File(dir, "marker").exists());
        MarkerFileHelper.writeStringToFile(dir, "marker", "new");
        assertEquals("new", MarkerFileHelper.readStringFromFile(dir, "marker", ""));
        MarkerFileHelper.writeStringToFile(dir, "marker", "");
        assertFalse(new File(dir, "marker").exists());
        assertEquals("fallback", MarkerFileHelper.readStringFromFile(dir, "marker", "fallback"));
    }

    @Test
    public void writeIfAbsentCreatesOnlyWhenMissing() {
        assertTrue(MarkerFileHelper.writeStringIfAbsentToFile(dir, "absent", "value"));
        assertEquals("value", MarkerFileHelper.readStringFromFile(dir, "absent", ""));

        MarkerFileHelper.writeStringToFile(dir, "present", "original");
        assertFalse(MarkerFileHelper.writeStringIfAbsentToFile(dir, "present", "new-value"));
        assertEquals("original", MarkerFileHelper.readStringFromFile(dir, "present", ""));
    }

    @Test
    public void concurrentWriteIfAbsentHasAtMostOneWinnerWithACompleteValue() throws Exception {
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String value = "v" + i;
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                if (MarkerFileHelper.writeStringIfAbsentToFile(dir, "race", value)) {
                    wins.incrementAndGet();
                }
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join(30_000);
        assertTrue("at most one winner", wins.get() <= 1);
        assertEquals(2, MarkerFileHelper.readStringFromFile(dir, "race", "").length());
    }

    @Test
    public void concurrentWritersNeverExposeAPartialMarker() throws Exception {
        StringBuilder a = new StringBuilder();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20_000; i++) {
            a.append((char) ('a' + i % 26));
            b.append((char) ('z' - i % 26));
        }
        List<String> values = Arrays.asList(a.toString(), b.toString(), "value-c");

        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<String> violation = new AtomicReference<>();
        List<Thread> writers = new ArrayList<>();
        for (String value : values) {
            Thread writer = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                for (int i = 0; i < 150 && violation.get() == null; i++) {
                    MarkerFileHelper.writeStringToFile(dir, "marker", value);
                }
            });
            writers.add(writer);
            writer.start();
        }
        Thread reader = new Thread(() -> {
            try {
                start.await();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            for (int i = 0; i < 10_000 && violation.get() == null; i++) {
                String read = MarkerFileHelper.readStringFromFile(dir, "marker", "");
                if (!read.isEmpty() && !values.contains(read)) {
                    violation.set(read.length() > 60 ? read.substring(0, 60) + "…" : read);
                    return;
                }
            }
        });
        reader.start();
        start.countDown();
        for (Thread writer : writers) writer.join(30_000);
        reader.join(30_000);

        assertNull("reader observed a partial marker: " + violation.get(), violation.get());
        assertTrue(writers.stream().noneMatch(Thread::isAlive));
    }

    @Test
    public void aFailedPromotionNeverDestroysTheExistingEntry() throws IOException {
        File directoryAsMarker = new File(dir, "target_conflict");
        assertTrue(directoryAsMarker.mkdir());
        File child = new File(directoryAsMarker, "sub.txt");
        assertTrue(child.createNewFile());

        assertFalse(MarkerFileHelper.writeStringToFile(dir, "target_conflict", "new_content"));
        assertTrue(directoryAsMarker.isDirectory());
        assertTrue(child.exists());
    }
}
