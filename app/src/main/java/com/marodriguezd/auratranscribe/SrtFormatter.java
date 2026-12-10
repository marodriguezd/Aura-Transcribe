package com.marodriguezd.auratranscribe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure SubRip (.srt) rendering: cue numbering from 1, {@code HH:MM:SS,mmm}
 * timestamps and one text block per cue. No line wrapping is attempted — a
 * cue's text is emitted trimmed, as a single block, and the player wraps it.
 *
 * <p>Cues with null or blank text are skipped (numbering stays contiguous),
 * negative times clamp to zero, and an end that does not come after its start
 * is raised to {@code start + 1} ms so every emitted cue is valid.
 */
public final class SrtFormatter {

    /** One subtitle cue: absolute start/end in milliseconds plus its text. */
    public static final class Cue {
        public final long startMs;
        public final long endMs;
        public final String text;

        public Cue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    private SrtFormatter() {
    }

    /** Formats one timestamp as {@code HH:MM:SS,mmm} (hours grow past 99). */
    public static String formatTimestamp(long ms) {
        long clamped = Math.max(0L, ms);
        long hours = clamped / 3_600_000L;
        long minutes = (clamped % 3_600_000L) / 60_000L;
        long seconds = (clamped % 60_000L) / 1_000L;
        long millis = clamped % 1_000L;
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d",
                hours, minutes, seconds, millis);
    }

    /** Renders the cues as a complete .srt document ("" when nothing usable). */
    public static String format(List<Cue> cues) {
        if (cues == null || cues.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        int number = 0;
        for (Cue cue : usable(cues)) {
            number++;
            long start = Math.max(0L, cue.startMs);
            long end = Math.max(start + 1L, cue.endMs);
            out.append(number).append('\n');
            out.append(formatTimestamp(start)).append(" --> ")
                    .append(formatTimestamp(end)).append('\n');
            out.append(cue.text.trim()).append('\n');
            out.append('\n');
        }
        return out.toString();
    }

    /** The cues that would be emitted, in order, with blank texts removed. */
    static List<Cue> usable(List<Cue> cues) {
        List<Cue> out = new ArrayList<>();
        if (cues == null) return out;
        for (Cue cue : cues) {
            if (cue == null || cue.text == null || cue.text.trim().isEmpty()) continue;
            out.add(cue);
        }
        return out;
    }
}
