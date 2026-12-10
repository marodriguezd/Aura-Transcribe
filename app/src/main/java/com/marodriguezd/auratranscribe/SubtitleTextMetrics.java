package com.marodriguezd.auratranscribe;

final class SubtitleTextMetrics {
    private SubtitleTextMetrics() {}

    static boolean hasMeaningfulGrowth(String current, String previous) {
        if (previous == null || previous.trim().isEmpty()) return true;
        if (current == null || current.trim().isEmpty()) return false;
        if (endsWithPunctuation(current) && !endsWithPunctuation(previous)) return true;
        if (countCjk(current) - countCjk(previous) >= 2) return true;
        return current.trim().split("\\s+").length > previous.trim().split("\\s+").length;
    }

    static int countCjk(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3040 && c <= 0x30FF) || (c >= 0xAC00 && c <= 0xD7AF)) n++;
        }
        return n;
    }

    static boolean endsWithPunctuation(String s) {
        if (s == null) return false;
        String t = s.trim();
        return !t.isEmpty() && "，。！？、；：,.!?;".indexOf(t.charAt(t.length() - 1)) >= 0;
    }

    static boolean isPunctuationOnly(String text) {
        String t = text.trim();
        for (int i = 0; i < t.length(); i++) if (Character.isLetterOrDigit(t.charAt(i))) return false;
        return true;
    }
}
