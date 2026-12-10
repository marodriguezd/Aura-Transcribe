package com.marodriguezd.auratranscribe;

final class DictationSessionLimit {
    static final long LIMIT_MS = 5L * 60L * 1000L;
    static final long WARNING_LEAD_MS = 60L * 1000L;
    static final long WARNING_AT_MS = LIMIT_MS - WARNING_LEAD_MS;

    private DictationSessionLimit() {
    }

    static boolean shouldWarn(long elapsedMs) {
        return elapsedMs >= WARNING_AT_MS && elapsedMs < LIMIT_MS;
    }

    static boolean shouldStop(long elapsedMs) {
        return elapsedMs >= LIMIT_MS;
    }
}
