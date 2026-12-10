package com.marodriguezd.auratranscribe;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * On-device quick notes (the scratchpad Wispr Flow keeps, adapted): plain
 * text notes with a timestamp, stored in one marker-style file in
 * {@code filesDir()} through {@link MarkerFileHelper}, exactly like
 * {@link DictationHistory} — no database, no SharedPreferences, no new
 * permissions, nothing leaves the device.
 *
 * <p>Format: one line per note, newest first,
 * {@code <epochMillis>\t<base64(UTF-8 text)>}. Base64 keeps tabs and
 * newlines inside a note from breaking the line format, and malformed
 * lines are skipped on load instead of failing the whole store. The file
 * is capped at {@link #MAX_ENTRIES} notes and each text at
 * {@link #MAX_TEXT_CHARS} characters, so it stays small enough to rewrite
 * whole on every change. A note is identified by its timestamp: editing
 * keeps the original timestamp (and therefore its position), deleting
 * removes the line with that timestamp.
 *
 * <p>Besides the Notes screen, the floating overlay records into this
 * store when a dictation ends on the clipboard (no usable text field):
 * the clipboard behaviour is unchanged, the text simply also lands here
 * so it is not lost when the clipboard is overwritten. Recording runs on
 * a shared single-thread executor and the whole load → modify → write
 * cycle is serialized under {@link #STORE_LOCK}, like the history.
 */
public final class NotesStore {
    public static final String FILE_NAME = MarkerStore.NOTES;
    public static final int MAX_ENTRIES = 500;
    public static final int MAX_TEXT_CHARS = 4000;

    /** Serializes the load → modify → write cycle of every mutation. */
    private static final Object STORE_LOCK = new Object();

    /** One reusable writer thread for every recorded note. */
    private static final ExecutorService STORE_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "notes-store");
                thread.setDaemon(true);
                return thread;
            });

    private NotesStore() {
    }

    /** One stored note. */
    public static final class Entry {
        public final long timestampMillis;
        public final String text;

        public Entry(long timestampMillis, String text) {
            this.timestampMillis = timestampMillis;
            this.text = text;
        }
    }

    /**
     * Records one note off the calling thread. Blank or null text is
     * ignored, so an empty dictation never creates an empty note.
     */
    public static void record(Context context, String text) {
        if (context == null || text == null || text.trim().isEmpty()) return;
        final Context appContext = context.getApplicationContext();
        final String copy = text;
        STORE_EXECUTOR.execute(
                () -> record(appContext.getFilesDir(), copy, System.currentTimeMillis()));
    }

    /**
     * Synchronous variant used by {@link #record(Context, String)} and by
     * tests: prepends the note, caps the list and rewrites the file.
     * Returns the stored entries, newest first.
     */
    public static List<Entry> record(File filesDir, String text, long nowMillis) {
        synchronized (STORE_LOCK) {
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

    /**
     * Replaces the text of the note with the given timestamp, keeping the
     * timestamp (and its position in the list). A blank replacement or an
     * unknown timestamp changes nothing. Returns the stored entries.
     */
    public static List<Entry> update(File filesDir, long timestampMillis, String newText) {
        synchronized (STORE_LOCK) {
            List<Entry> entries = load(filesDir);
            if (newText == null || newText.trim().isEmpty()) return entries;
            String trimmed = newText.trim();
            if (trimmed.length() > MAX_TEXT_CHARS) {
                trimmed = trimmed.substring(0, MAX_TEXT_CHARS);
            }
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).timestampMillis == timestampMillis) {
                    entries.set(i, new Entry(timestampMillis, trimmed));
                    write(filesDir, entries);
                    return entries;
                }
            }
            return entries;
        }
    }

    /** Removes the note with the given timestamp. Returns the stored entries. */
    public static List<Entry> delete(File filesDir, long timestampMillis) {
        synchronized (STORE_LOCK) {
            List<Entry> entries = load(filesDir);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).timestampMillis == timestampMillis) {
                    entries.remove(i);
                    write(filesDir, entries);
                    return entries;
                }
            }
            return entries;
        }
    }

    /** Loads the stored notes, newest first. Never null, never throws. */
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
