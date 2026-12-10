package com.marodriguezd.auratranscribe;

/** Bounded transcript of finalized captions, with the absolute offset of its first char. */
final class CommittedTranscript {
    static final int MAX_CHARS = 600;

    private final StringBuilder text = new StringBuilder();
    private long base;

    void append(String piece) {
        if (text.length() > 0) text.append(' ');
        text.append(piece);
        int excess = text.length() - MAX_CHARS;
        if (excess > 0) {
            text.delete(0, excess);
            base += excess;
        }
    }

    void clear() {
        text.setLength(0);
        base = 0;
    }

    String text() { return text.toString(); }

    int length() { return text.length(); }

    long base() { return base; }
}
