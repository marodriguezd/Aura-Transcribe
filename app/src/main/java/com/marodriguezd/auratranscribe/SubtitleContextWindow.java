package com.marodriguezd.auratranscribe;

import java.util.LinkedHashMap;
import java.util.Map;

public final class SubtitleContextWindow {
    public static final int MAX_PREVIOUS_SOURCE_CHARS = 60;
    public static final long CONTEXT_EXPIRY_MS = 6_000L;
    public static final int CACHE_CAPACITY = 64;
    private String lastFinalSource = "", lastFinalTranslated, lastSourceLang;
    private long lastTimestampMs = 0L;
    private final LinkedHashMap<String, String> cache = new LruCache();

    private static final class LruCache extends LinkedHashMap<String, String> {
        LruCache() { super(16, 0.75f, true); }
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > CACHE_CAPACITY;
        }
    }

    public void recordFinal(String source, String translated, String sourceLang, long nowMs) {
        String s = source == null ? "" : source;
        lastFinalSource = s.length() > MAX_PREVIOUS_SOURCE_CHARS ? s.substring(0, MAX_PREVIOUS_SOURCE_CHARS) : s;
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
        return lastFinalSource != null && !lastFinalSource.isEmpty() && lastSourceLang != null
                && lastSourceLang.equals(sourceLang) && nowMs - lastTimestampMs <= CONTEXT_EXPIRY_MS;
    }

    public String effectiveContextPrefix(String sourceLang, long nowMs) {
        return hasValidContext(sourceLang, nowMs) ? lastFinalSource : "";
    }

    public String buildPayload(String currentSource, String sourceLang, long nowMs) {
        String s = currentSource == null ? "" : currentSource;
        return hasValidContext(sourceLang, nowMs) && !lastFinalSource.isEmpty() ? lastFinalSource + "\n" + s : s;
    }

    public String extractTranslated(String rawTranslated) {
        if (rawTranslated == null) return "";
        int idx = rawTranslated.lastIndexOf('\n');
        if (idx >= 0) return rawTranslated.substring(idx + 1).trim();
        if (lastFinalTranslated == null || lastFinalTranslated.isEmpty()
                || !rawTranslated.startsWith(lastFinalTranslated)) {
            return rawTranslated.trim();
        }
        String rest = rawTranslated.substring(lastFinalTranslated.length());
        int i = 0;
        while (i < rest.length() && (Character.isWhitespace(rest.charAt(i)) || isPunctuation(rest.charAt(i)))) i++;
        return rest.substring(i).trim();
    }

    private static boolean isPunctuation(char c) {
        switch (c) {
            case '.': case ',': case '!': case '?': case ';': case ':':
            case '。': case '，': case '、': case '！': case '？': case '：': case '；': case '…':
                return true;
            default:
                return false;
        }
    }

    public static String cacheKey(String sourceLang, String targetLang, String contextPrefix,
                                  String sourceText) {
        return orEmpty(sourceLang) + ":" + orEmpty(targetLang)
                + "|" + orEmpty(contextPrefix) + "|" + orEmpty(sourceText);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    public String getCached(String sourceLang, String targetLang, String contextPrefix, String sourceText) {
        return cache.get(cacheKey(sourceLang, targetLang, contextPrefix, sourceText));
    }

    public void putCached(String sourceLang, String targetLang, String contextPrefix,
                          String sourceText, String translated) {
        cache.put(cacheKey(sourceLang, targetLang, contextPrefix, sourceText), translated);
    }

    public void clearCache() { cache.clear(); }

    public String getLastFinalSource() { return lastFinalSource; }
    public String getLastFinalTranslated() { return lastFinalTranslated; }
    public String getLastSourceLang() { return lastSourceLang; }
    public long getLastTimestampMs() { return lastTimestampMs; }
    public int cacheSize() { return cache.size(); }
}
