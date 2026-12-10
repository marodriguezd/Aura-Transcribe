package com.marodriguezd.auratranscribe;

final class RecognitionSessionPolicy {
    private int currentSessionId;

    synchronized int begin() { return ++currentSessionId; }
    synchronized int cancel() { return ++currentSessionId; }
    synchronized boolean accepts(int sessionId) { return currentSessionId > 0 && sessionId == currentSessionId; }

    static boolean isUsablePartial(String text) { return text != null && !text.trim().isEmpty(); }

    static String preferredText(String refined, String raw) {
        return refined != null && !refined.trim().isEmpty() ? refined : raw;
    }
}
