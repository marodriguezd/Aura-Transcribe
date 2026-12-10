package com.marodriguezd.auratranscribe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded in-memory log of the finalized captions of one live-subtitle
 * session, kept only so the session can be exported as .srt when it ends.
 *
 * <p>The native callback ({@code onSubtitleText}) carries no timestamps, so
 * a cue's start is the moment its finalized text was committed in the
 * service, relative to the session start — honest to the second, not
 * sample-accurate. A cue's end is the next cue's start; the last cue ends at
 * the session end, with a {@link #MIN_CUE_DURATION_MS} floor so a caption
 * committed in the final instant still shows. When the cap is reached the
 * oldest cues are dropped (their absolute offsets are kept, so the surviving
 * cues still line up with the session timeline).
 */
public final class SubtitleCueLog {
    public static final int MAX_CUES = 500;
    public static final long MIN_CUE_DURATION_MS = 1000L;

    private static final class Entry {
        final long startMs;
        final String text;

        Entry(long startMs, String text) {
            this.startMs = startMs;
            this.text = text;
        }
    }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();

    /** Records one finalized caption at {@code atMs} into the session. */
    public synchronized void add(long atMs, String text) {
        if (text == null || text.trim().isEmpty()) return;
        entries.addLast(new Entry(Math.max(0L, atMs), text.trim()));
        while (entries.size() > MAX_CUES) entries.removeFirst();
    }

    public synchronized boolean isEmpty() {
        return entries.isEmpty();
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }

    /**
     * Builds the session's cues: each entry ends where the next one starts,
     * and the last one ends at {@code sessionEndMs} (never before
     * {@code start + MIN_CUE_DURATION_MS}).
     */
    public synchronized List<SrtFormatter.Cue> buildCues(long sessionEndMs) {
        List<SrtFormatter.Cue> cues = new ArrayList<>(entries.size());
        Entry previous = null;
        for (Entry entry : entries) {
            if (previous != null) {
                cues.add(new SrtFormatter.Cue(previous.startMs,
                        Math.max(previous.startMs + 1L, entry.startMs), previous.text));
            }
            previous = entry;
        }
        if (previous != null) {
            long end = Math.max(sessionEndMs, previous.startMs + MIN_CUE_DURATION_MS);
            cues.add(new SrtFormatter.Cue(previous.startMs, end, previous.text));
        }
        return cues;
    }
}
