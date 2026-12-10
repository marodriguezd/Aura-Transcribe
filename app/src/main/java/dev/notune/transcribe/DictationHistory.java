package dev.notune.transcribe;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight on-device history of finished dictations, feeding the Wispr-style
 * home (stats card + Today list). No new database, no SharedPreferences, no new
 * permissions: one marker-style file in {@code filesDir()}, written atomically
 * through {@link MarkerFileHelper}, exactly like the other plain markers.
 *
 * <p>Format: one line per entry, newest first,
 * {@code <epochMillis>\t<base64(UTF-8 text)>}. Base64 keeps tabs and newlines
 * inside a dictation from breaking the line format, and malformed lines are
 * skipped on load instead of failing the whole history. The file is capped at
 * {@link #MAX_ENTRIES} entries and each text at {@link #MAX_TEXT_CHARS}
 * characters, so it stays small enough to rewrite whole on every dictation.
 *
 * <p>Only the floating overlay records into it (one line in
 * {@code FloatingOverlayService.deliverFinalText}); the IME, the voice popup
 * and file transcription do not feed the history yet. Recording runs on a
 * shared single-thread executor so the overlay callback stays O(1) and never
 * does disk I/O on the UI thread, and the whole load → prepend → write cycle
 * is serialized under {@link #RECORD_LOCK}: two dictations delivered back to
 * back can no longer read the same file state and silently overwrite each
 * other's entry.
 */
public final class DictationHistory {
    public static final String FILE_NAME = MarkerStore.DICTATION_HISTORY;
    public static final int MAX_ENTRIES = 50;
    public static final int MAX_TEXT_CHARS = 2000;

    /** Serializes the load → prepend → write cycle of {@link #record}. */
    private static final Object RECORD_LOCK = new Object();

    /** One reusable writer thread for every recorded dictation. */
    private static final ExecutorService RECORD_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "dictation-history");
                thread.setDaemon(true);
                return thread;
            });

    private DictationHistory() {
    }

    /** One finished dictation. */
    public static final class Entry {
        public final long timestampMillis;
        public final String text;

        public Entry(long timestampMillis, String text) {
            this.timestampMillis = timestampMillis;
            this.text = text;
        }

        public int wordCount() {
            return countWords(text);
        }
    }

    /**
     * Records one finished dictation off the calling thread. Blank or null
     * text is ignored, so empty results never pollute the history.
     */
    public static void record(Context context, String text) {
        if (context == null || text == null || text.trim().isEmpty()) return;
        final Context appContext = context.getApplicationContext();
        final String copy = text;
        RECORD_EXECUTOR.execute(
                () -> record(appContext.getFilesDir(), copy, System.currentTimeMillis()));
    }

    /**
     * Synchronous variant used by {@link #record(Context, String)} and by
     * tests: prepends the dictation, caps the list and rewrites the file.
     * Returns the stored entries, newest first. The full cycle runs under
     * {@link #RECORD_LOCK} so concurrent callers cannot lose each other's
     * entries.
     */
    public static List<Entry> record(File filesDir, String text, long nowMillis) {
        synchronized (RECORD_LOCK) {
            List<Entry> entries = load(filesDir);
            if (text == null || text.trim().isEmpty()) return entries;
            String trimmed = text.trim();
            if (trimmed.length() > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS);
            }
            entries.add(0, new Entry(nowMillis, trimmed));
            while (entries.size() > MAX_ENTRIES) {
                entries.remove(entries.size() - 1);
            }
            write(filesDir, entries);
            return entries;
        }
    }

    /** Loads the stored entries, newest first. Never null, never throws. */
    public static List<Entry> load(File filesDir) {
        List<Entry> entries = new ArrayList<>();
        if (filesDir == null) return entries;
        String raw = MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, null);
        if (raw == null || raw.isEmpty()) return entries;
        for (String line : raw.split("\n")) {
            Entry entry = parseLine(line);
            if (entry != null) entries.add(entry);
        }
        entries.sort((a, b) -> Long.compare(b.timestampMillis, a.timestampMillis));
        return entries;
    }

    /** Words across all entries, for the home stats card. */
    public static long totalWords(List<Entry> entries) {
        long total = 0;
        if (entries == null) return total;
        for (Entry entry : entries) {
            total += entry.wordCount();
        }
        return total;
    }

    /** Entries dictated on the same local calendar day as {@code nowMillis}. */
    public static List<Entry> today(List<Entry> entries, long nowMillis) {
        List<Entry> result = new ArrayList<>();
        if (entries == null) return result;
        for (Entry entry : entries) {
            if (isSameDay(entry.timestampMillis, nowMillis)) result.add(entry);
        }
        return result;
    }

    /** Word count of one text: whitespace-separated tokens. */
    public static int countWords(String text) {
        if (text == null) return 0;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return 0;
        return trimmed.split("\\s+").length;
    }

    static boolean isSameDay(long firstMillis, long secondMillis) {
        Calendar first = Calendar.getInstance();
        first.setTimeInMillis(firstMillis);
        Calendar second = Calendar.getInstance();
        second.setTimeInMillis(secondMillis);
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    private static Entry parseLine(String line) {
        if (line == null) return null;
        int tab = line.indexOf('\t');
        if (tab <= 0) return null;
        long timestamp;
        try {
            timestamp = Long.parseLong(line.substring(0, tab));
        } catch (NumberFormatException e) {
            return null;
        }
        String encoded = line.substring(tab + 1);
        if (encoded.isEmpty()) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (text.trim().isEmpty()) return null;
            return new Entry(timestamp, text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void write(File filesDir, List<Entry> entries) {
        if (filesDir == null) return;
        StringBuilder sb = new StringBuilder();
        for (Entry entry : entries) {
            sb.append(entry.timestampMillis).append('\t')
                    .append(Base64.getEncoder().encodeToString(
                            entry.text.getBytes(StandardCharsets.UTF_8)))
                    .append('\n');
        }
        MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString());
    }
}
