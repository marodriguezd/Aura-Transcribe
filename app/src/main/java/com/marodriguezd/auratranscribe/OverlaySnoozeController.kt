package com.marodriguezd.auratranscribe

import java.util.function.LongConsumer

/** Snooze state of the floating pill: persisted deadline plus its return timer. */
class OverlaySnoozeController(
    private val storage: Storage,
    private val schedule: LongConsumer,
    private val cancel: Runnable,
) {
    interface Storage {
        fun read(): String?

        fun write(value: String?)
    }

    private var snoozed: Boolean = false

    fun isSnoozed(): Boolean = snoozed

    fun snooze(nowMs: Long) {
        snoozed = true
        storage.write(OverlayPillPolicy.snoozeMarker(nowMs))
        schedule.accept(OverlayPillPolicy.SNOOZE_MS)
    }

    fun restore(nowMs: Long): Boolean {
        val remaining = OverlayPillPolicy.snoozeRemaining(storage.read(), nowMs)
        snoozed = remaining > 0L
        if (remaining < 0L) return false
        if (remaining == 0L) {
            storage.write(null)
            return false
        }
        schedule.accept(remaining)
        return true
    }

    fun leave(): Boolean {
        if (!snoozed) return false
        clear()
        return true
    }

    /** Ends the snooze without touching the window, for a destroyed service. */
    fun clear() {
        snoozed = false
        cancel.run()
        storage.write(null)
    }
}
