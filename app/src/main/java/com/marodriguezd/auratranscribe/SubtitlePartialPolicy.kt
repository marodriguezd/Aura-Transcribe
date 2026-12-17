package com.marodriguezd.auratranscribe

/** When a subtitle partial may start its translation request. */
internal object SubtitlePartialPolicy {
    const val DEBOUNCE_MS = 380L

    enum class Action {
        TRANSLATE,
        DEFER,
        WAIT
    }

    @JvmStatic
    fun decide(busy: Boolean, sinceLastMs: Long): Action {
        if (busy) return Action.WAIT
        return if (sinceLastMs < DEBOUNCE_MS) Action.DEFER else Action.TRANSLATE
    }

    @JvmStatic
    fun deferDelayMs(sinceLastMs: Long): Long = DEBOUNCE_MS - sinceLastMs
}
