package com.marodriguezd.auratranscribe;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight on-device history of finished dictations, feeding the Wispr-style
 * home (stats card + full, searchable history list). No new database, no
 * SharedPreferences, no new permissions: one marker-style file in
 * {@code filesDir()}, written atomically through {@link MarkerFileHelper},
 * exactly like the other plain markers.
 *
 * <p>Format: one line per entry, newest first,
 * {@code <epochMillis>\t<base64(UTF-8 text)>[\t<surface>[\t<durationMs>[\t<base64(raw text)>]]]}.
 * Base64 keeps tabs and newlines inside a dictation from breaking the line
 * format, and malformed lines are skipped on load instead of failing the
 * whole history. The trailing fields are optional: files written before
 * they existed load with a {@code null} surface,
 * {@link #UNKNOWN_DURATION_MS} and a {@code null} raw text, and the writer
 * only appends them when a surface, a duration or a raw text is known, so
 * old and new lines mix freely in one file. The raw text is the transcript
 * as the surface received it from the ASR engine, before refinement, the
 * dictionary stage and snippet expansion; it is stored only when it differs
 * from the delivered text (see {@link #normalizeRawText}), so the history
 * screen can show what the pipeline changed. The file is capped at
 * {@link #MAX_ENTRIES} entries and each text at {@link #MAX_TEXT_CHARS}
 * characters; the whole load → prepend → write cycle stays cheap because
 * recording runs on a background executor.
 *
 * <p>Every surface that delivers a finished dictation records into it: the
 * floating overlay ({@link #SURFACE_BUBBLE}), the voice popup
 * ({@link #SURFACE_POPUP}), the system recognition service
 * ({@link #SURFACE_SERVICE}) and file transcription ({@link #SURFACE_FILE}).
 * The IME is the one exception: its delivery path lives entirely inside the
 * frozen {@code RustInputMethodService} (and the Rust bridges), so it cannot
 * be fed without touching a frozen file — see progress.md §2.AK. Recording
 * runs on a shared single-thread executor so delivery callbacks stay O(1)
 * and never do disk I/O on the UI thread, and the whole cycle is serialized
 * under {@link #RECORD_LOCK}: two dictations delivered back to back can no
 * longer read the same file state and silently overwrite each other's entry.
 */
public final class DictationHistory {
    public static final String FILE_NAME = MarkerStore.DICTATION_HISTORY;
    public static final int MAX_ENTRIES = 500;
    public static final int MAX_TEXT_CHARS = 2000;

    /** Surface tags stored in the optional third field of an entry line. */
    public static final String SURFACE_BUBBLE = "bubble";
    public static final String SURFACE_IME = "ime";
    public static final String SURFACE_POPUP = "popup";
    public static final String SURFACE_FILE = "file";
    public static final String SURFACE_SERVICE = "service";

    /** Duration value for entries whose surface did not measure one. */
    public static final long UNKNOWN_DURATION_MS = -1L;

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
        /** Producing surface (one of the {@code SURFACE_*} tags), or null for
         *  entries written before the field existed. */
        public final String surface;
        /** Dictation duration when the surface measured one, else
         *  {@link #UNKNOWN_DURATION_MS}. */
        public final long durationMs;
        /** The transcript as the surface received it from the ASR engine,
         *  before refinement, the dictionary stage and snippet expansion,
         *  or null when it matched the delivered text (or for entries
         *  written before the field existed). */
        public final String rawText;

        public Entry(long timestampMillis, String text) {
            this(timestampMillis, text, null, UNKNOWN_DURATION_MS, null);
        }

        public Entry(long timestampMillis, String text, String surface, long durationMs) {
            this(timestampMillis, text, surface, durationMs, null);
        }

        public Entry(long timestampMillis, String text, String surface, long durationMs,
                     String rawText) {
            this.timestampMillis = timestampMillis;
            this.text = text;
            this.surface = surface;
            this.durationMs = durationMs;
            this.rawText = rawText;
        }

        public int wordCount() {
            return countWords(text);
        }

        /** True when a distinct raw transcript is stored for comparison. */
        public boolean hasRawText() {
            return rawText != null && !rawText.equals(text);
        }

        /** Same stored entry: same timestamp and same text. */
        boolean sameEntry(Entry other) {
            return other != null
                    && timestampMillis == other.timestampMillis
                    && text.equals(other.text);
        }
    }

    /**
     * Records one finished dictation off the calling thread. Blank or null
     * text is ignored, so empty results never pollute the history.
     */
    public static void record(Context context, String text) {
        record(context, text, null, UNKNOWN_DURATION_MS);
    }

    /** Records with the producing surface and, when known, its duration. */
    public static void record(Context context, String text, String surface, long durationMs) {
        record(context, text, surface, durationMs, null);
    }

    /**
     * Records with the surface, its duration and the raw ASR transcript the
     * surface started from, so the history can show what the pipeline
     * changed. A raw text that matches the delivered text is not stored
     * (see {@link #normalizeRawText}).
     */
    public static void record(Context context, String text, String surface, long durationMs,
                              String rawText) {
        if (context == null || text == null || text.trim().isEmpty()) return;
        final Context appContext = context.getApplicationContext();
        final String copy = text;
        RECORD_EXECUTOR.execute(
                () -> record(appContext.getFilesDir(), copy, System.currentTimeMillis(),
                        surface, durationMs, rawText));
    }

    /**
     * Synchronous variant used by {@link #record(Context, String)} and by
     * tests: prepends the dictation, caps the list and rewrites the file.
     * Returns the stored entries, newest first. The full cycle runs under
     * {@link #RECORD_LOCK} so concurrent callers cannot lose each other's
     * entries.
     */
    public static List<Entry> record(File filesDir, String text, long nowMillis) {
        return record(filesDir, text, nowMillis, null, UNKNOWN_DURATION_MS);
    }

    /** Synchronous variant that also stores the surface and duration. */
    public static List<Entry> record(File filesDir, String text, long nowMillis,
                                     String surface, long durationMs) {
        return record(filesDir, text, nowMillis, surface, durationMs, null);
    }

    /** Synchronous variant that also stores the raw ASR transcript. */
    public static List<Entry> record(File filesDir, String text, long nowMillis,
                                     String surface, long durationMs, String rawText) {
        synchronized (RECORD_LOCK) {
            List<Entry> entries = load(filesDir);
            if (text == null || text.trim().isEmpty()) return entries;
            String trimmed = text.trim();
            if (trimmed.length() > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS);
            }
            entries.add(0, new Entry(nowMillis, trimmed, surface, durationMs,
                    normalizeRawText(rawText, trimmed)));
            while (entries.size() > MAX_ENTRIES) {
                entries.remove(entries.size() - 1);
            }
            write(filesDir, entries);
            return entries;
        }
    }

    /**
     * The stored form of a raw transcript: trimmed, capped at
     * {@link #MAX_TEXT_CHARS}, and null when there is nothing to compare —
     * a null or blank raw text, or one that matches the delivered text, so
     * unchanged dictations carry no redundant copy.
     */
    static String normalizeRawText(String rawText, String deliveredText) {
        if (rawText == null || deliveredText == null) return null;
        String trimmed = rawText.trim();
        if (trimmed.isEmpty() || trimmed.equals(deliveredText)) return null;
        if (trimmed.length() > MAX_TEXT_CHARS) {
            trimmed = trimmed.substring(0, MAX_TEXT_CHARS);
        }
        return trimmed;
    }

    /**
     * Removes the one stored entry matching {@code entry} (timestamp + text)
     * and rewrites the file. Returns true when an entry was removed. Runs
     * under {@link #RECORD_LOCK} so it cannot race a concurrent record.
     */
    public static boolean deleteEntry(File filesDir, Entry entry) {
        if (filesDir == null || entry == null) return false;
        synchronized (RECORD_LOCK) {
            List<Entry> entries = load(filesDir);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).sameEntry(entry)) {
                    entries.remove(i);
                    write(filesDir, entries);
                    return true;
                }
            }
            return false;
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

    /**
     * Entries whose text contains {@code query}, case-insensitive. A null or
     * blank query returns every entry, so the home list can pass the raw
     * search-box content. Order is preserved.
     */
    public static List<Entry> search(List<Entry> entries, String query) {
        List<Entry> result = new ArrayList<>();
        if (entries == null) return result;
        if (query == null || query.trim().isEmpty()) {
            result.addAll(entries);
            return result;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        for (Entry entry : entries) {
            if (entry.text.toLowerCase(Locale.ROOT).contains(needle)) result.add(entry);
        }
        return result;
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
        String[] fields = line.split("\t", -1);
        if (fields.length < 2) return null;
        long timestamp;
        try {
            timestamp = Long.parseLong(fields[0]);
        } catch (NumberFormatException e) {
            return null;
        }
        String encoded = fields[1];
        if (encoded.isEmpty()) return null;
        String text;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            text = new String(bytes, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (text.trim().isEmpty()) return null;
        String surface = null;
        long durationMs = UNKNOWN_DURATION_MS;
        String rawText = null;
        if (fields.length >= 3 && !fields[2].isEmpty()) surface = fields[2];
        if (fields.length >= 4) {
            try {
                durationMs = Long.parseLong(fields[3]);
            } catch (NumberFormatException e) {
                durationMs = UNKNOWN_DURATION_MS;
            }
        }
        if (fields.length >= 5 && !fields[4].isEmpty()) {
            try {
                String decoded = new String(Base64.getDecoder().decode(fields[4]),
                        StandardCharsets.UTF_8);
                // A corrupt raw field costs the comparison, never the entry.
                if (!decoded.trim().isEmpty()) rawText = decoded;
            } catch (IllegalArgumentException e) {
                rawText = null;
            }
        }
        return new Entry(timestamp, text, surface, durationMs, rawText);
    }

    private static void write(File filesDir, List<Entry> entries) {
        if (filesDir == null) return;
        StringBuilder sb = new StringBuilder();
        for (Entry entry : entries) {
            sb.append(entry.timestampMillis).append('\t')
                    .append(Base64.getEncoder().encodeToString(
                            entry.text.getBytes(StandardCharsets.UTF_8)));
            if (entry.surface != null || entry.durationMs != UNKNOWN_DURATION_MS
                    || entry.rawText != null) {
                sb.append('\t').append(entry.surface != null ? entry.surface : "");
                if (entry.durationMs != UNKNOWN_DURATION_MS || entry.rawText != null) {
                    // The duration slot stays (empty when unknown) whenever
                    // a raw text follows, so the fields stay positional.
                    sb.append('\t');
                    if (entry.durationMs != UNKNOWN_DURATION_MS) {
                        sb.append(entry.durationMs);
                    }
                    if (entry.rawText != null) {
                        sb.append('\t').append(Base64.getEncoder().encodeToString(
                                entry.rawText.getBytes(StandardCharsets.UTF_8)));
                    }
                }
            }
            sb.append('\n');
        }
        MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString());
    }
}
