package com.marodriguezd.auratranscribe;

import java.util.ArrayDeque;

/** Bounded history of rendered caption segments plus the display window start. */
public final class CaptionSegmentBuffer {
    public static final int MAX_SEGMENTS = 24;

    private static final class Segment {
        final String shown;
        final boolean finalText;

        Segment(String shown, boolean finalText) {
            this.shown = shown;
            this.finalText = finalText;
        }
    }

    private final ArrayDeque<Segment> segments = new ArrayDeque<>();
    private int windowStart;

    public void add(String shown, boolean finalText) {
        segments.addLast(new Segment(shown, finalText));
        while (segments.size() > MAX_SEGMENTS) {
            Segment first = segments.peekFirst();
            if (first != null && !first.finalText) break;
            Segment removed = segments.removeFirst();
            if (removed != null && removed.shown != null) {
                windowStart = Math.max(0, windowStart - removed.shown.length() - 1);
            }
        }
    }

    public void clear() {
        segments.clear();
        windowStart = 0;
    }

    public String text() {
        StringBuilder out = new StringBuilder();
        for (Segment s : segments) out.append(s.shown).append(' ');
        return out.toString();
    }

    public int windowStart() { return windowStart; }

    public void setWindowStart(int start) { windowStart = start; }
}
