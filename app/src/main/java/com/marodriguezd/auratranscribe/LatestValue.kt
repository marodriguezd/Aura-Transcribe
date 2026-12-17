package com.marodriguezd.auratranscribe

/**
 * Single-slot holder for a value produced faster than it is consumed.
 *
 * [set] keeps only the newest value and [take] hands it to the
 * consumer once, so a background writer can coalesce a burst of
 * updates without a queue growing in between.
 */
class LatestValue {
    private var value: String? = null

    @Synchronized
    fun set(value: String?) {
        this.value = value
    }

    @Synchronized
    fun take(): String? {
        val current = value
        value = null
        return current
    }
}
