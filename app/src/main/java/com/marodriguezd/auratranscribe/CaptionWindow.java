package com.marodriguezd.auratranscribe;

/** Offset math for the visible caption window. */
final class CaptionWindow {
    private CaptionWindow() {}

    static int clamp(long offset, int length) {
        return (int) Math.max(0, Math.min(offset, (long) length));
    }

    static int skipSpaces(String text, int start) {
        while (start < text.length() && text.charAt(start) == ' ') start++;
        return start;
    }

    static int visibleStart(String text, int start) {
        return skipSpaces(text, clamp(start, text.length()));
    }

    static int tailIndex(int tailStart, int windowStart) {
        int index = tailStart - windowStart;
        return index < 0 ? -1 : index;
    }

    static int advance(int start, int cut, int length) {
        return Math.min(length, start + cut);
    }
}
