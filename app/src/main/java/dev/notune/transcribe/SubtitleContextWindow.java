package dev.notune.transcribe;

import java.util.LinkedHashMap;
import java.util.Map;

public final class SubtitleContextWindow {
    public static final int MAX_PREVIOUS_SOURCE_CHARS = 60;
    public static final long CONTEXT_EXPIRY_MS = 6_000L;
    public static final int CACHE_CAPACITY = 64;
    private String lastFinalSource = "";
    private String lastFinalTranslated = null;
    private String lastSourceLang = null;
    private long lastTimestampMs = 0L;
    private final LinkedHashMap<String, String> cache;

    public SubtitleContextWindow() {
        this.cache = new LinkedHashMap<String, String>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > CACHE_CAPACITY;
            }
        };
    }

    public void recordFinal(String source, String translated, String sourceLang, long nowMs) {
        String s = source == null ? "" : source;
        if (s.length() > MAX_PREVIOUS_SOURCE_CHARS) {
            s = s.substring(0, MAX_PREVIOUS_SOURCE_CHARS);
        }
        lastFinalSource = s;
        lastFinalTranslated = translated;
        lastSourceLang = sourceLang;
        lastTimestampMs = nowMs;
    }

    public void reset() {
        lastFinalSource = "";
        lastFinalTranslated = null;
        lastSourceLang = null;
        lastTimestampMs = 0L;
    }

    public boolean hasValidContext(String sourceLang, long nowMs) {
        if (lastFinalSource == null || lastFinalSource.isEmpty()) return false;
        if (lastSourceLang == null || !lastSourceLang.equals(sourceLang)) return false;
        if (nowMs - lastTimestampMs > CONTEXT_EXPIRY_MS) return false;
        return true;
    }

    public String effectiveContextPrefix(String sourceLang, long nowMs) {
        return hasValidContext(sourceLang, nowMs) ? lastFinalSource : "";
    }

    public String buildPayload(String currentSource, String sourceLang, long nowMs) {
        if (currentSource == null) currentSource = "";
        if (!hasValidContext(sourceLang, nowMs) || lastFinalSource.isEmpty()) {
            return currentSource;
        }
        return lastFinalSource + "\n" + currentSource;
    }

    public String extractTranslated(String rawTranslated) {
        if (rawTranslated == null) return "";
        int idx = rawTranslated.lastIndexOf('\n');
        if (idx >= 0) {
            return rawTranslated.substring(idx + 1).trim();
        }
        if (lastFinalTranslated != null && !lastFinalTranslated.isEmpty()
                && rawTranslated.startsWith(lastFinalTranslated)) {
            String rest = rawTranslated.substring(lastFinalTranslated.length());
            int i = 0;
            while (i < rest.length()) {
                char c = rest.charAt(i);
                if (!Character.isWhitespace(c) && !isPunctuation(c)) break;
                i++;
            }
            return rest.substring(i).trim();
        }
        return rawTranslated.trim();
    }

    private static boolean isPunctuation(char c) {
        return c == '.' || c == ',' || c == '!' || c == '?' || c == ';' || c == ':'
                || c == '。' || c == '，' || c == '、' || c == '！' || c == '？'
                || c == '：' || c == '；' || c == '…';
    }

    public static String cacheKey(String sourceLang, String targetLang,
                                 String contextPrefix, String sourceText) {
        String s = sourceLang == null ? "" : sourceLang;
        String t = targetLang == null ? "" : targetLang;
        String c = contextPrefix == null ? "" : contextPrefix;
        String x = sourceText == null ? "" : sourceText;
        return s + ":" + t + "|" + c + "|" + x;
    }

    public String getCached(String sourceLang, String targetLang,
                            String contextPrefix, String sourceText) {
        return cache.get(cacheKey(sourceLang, targetLang, contextPrefix, sourceText));
    }

    public void putCached(String sourceLang, String targetLang,
                          String contextPrefix, String sourceText, String translated) {
        cache.put(cacheKey(sourceLang, targetLang, contextPrefix, sourceText), translated);
    }

    public void clearCache() {
        cache.clear();
    }

    public String getLastFinalSource() { return lastFinalSource; }
    public String getLastFinalTranslated() { return lastFinalTranslated; }
    public String getLastSourceLang() { return lastSourceLang; }
    public long getLastTimestampMs() { return lastTimestampMs; }
    public int cacheSize() { return cache.size(); }
}
