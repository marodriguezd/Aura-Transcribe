package com.marodriguezd.auratranscribe

object DictationSessionLimit {
    const val LIMIT_MS: Long = 5L * 60L * 1000L
    const val WARNING_LEAD_MS: Long = 60L * 1000L
    const val WARNING_AT_MS: Long = LIMIT_MS - WARNING_LEAD_MS

    @JvmStatic
    fun shouldWarn(elapsedMs: Long): Boolean {
        return elapsedMs >= WARNING_AT_MS && elapsedMs < LIMIT_MS
    }

    @JvmStatic
    fun shouldStop(elapsedMs: Long): Boolean {
        return elapsedMs >= LIMIT_MS
    }
}
