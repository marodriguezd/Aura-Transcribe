package com.marodriguezd.auratranscribe

import java.util.ArrayDeque

/**
 * The live-subtitle presentation hold (grill S1/S4/S5; technical
 * design §1): the layer that sits behind `onSubtitleText` and
 * decides WHEN a closed sentence enters the committed caption
 * window. It holds and schedules only — it never transforms text
 * (AGENTS.md §8: the engine's §8.3 correction stays the last text
 * transform, upstream of every final this policy receives).
 *
 * The rules it keeps:
 *  - Partials are never published (S1): a sentence appears whole,
 *    when it closes, after its delay — never word by word.
 *  - Publication is strictly in close order (design M4): a cue
 *    leaves only when every cue closed before it has left.
 *  - A cue publishes when it is ready AND its delay has expired.
 *    In the no-translation regime a cue is ready the moment it
 *    closes; the translation regime (Pieza 2) closes cues unready
 *    and completes them when their translation lands, so a slow
 *    translation holds its cue — and, by the order rule, the ones
 *    behind it — instead of ever showing the original (S3/T3).
 *
 * Pure JVM: every instant arrives as a parameter (milliseconds on
 * the caller's monotonic clock), so tests drive it without a
 * device. Not thread-safe; the service calls it on the main thread
 * only, like the rest of its display state.
 */
class SubtitleHoldPolicy(private val delayMs: Long) {

    /** One closed sentence waiting out its hold. */
    private class HeldCue(var text: String, val closedAtMs: Long, var ready: Boolean)

    private val held = ArrayDeque<HeldCue>()

    /**
     * A partial is accepted and discarded by design: nothing that
     * has not closed is ever published, so there is nothing to hold.
     * The door exists so the service hands every callback to the
     * policy and the never-publish rule is pinned in one place.
     */
    fun onPartial(text: String, atMs: Long) {
        // Deliberately nothing: partials are not held and never shown.
    }

    /** Closes a sentence into the hold, ready to publish once its delay expires. */
    fun onFinal(text: String, closedAtMs: Long) {
        onFinal(text, closedAtMs, ready = true)
    }

    /**
     * Closes a sentence into the hold. With [ready] false the cue
     * waits for [completeOldestPending] (Pieza 2's translation)
     * before its delay can publish it.
     */
    fun onFinal(text: String, closedAtMs: Long, ready: Boolean) {
        held.addLast(HeldCue(text, closedAtMs, ready))
    }

    /**
     * Pieza 2: the oldest cue still waiting on its producer receives
     * its display text and becomes ready. Returns false when no cue
     * is waiting.
     */
    fun completeOldestPending(text: String): Boolean {
        val cue = held.firstOrNull { !it.ready } ?: return false
        cue.text = text
        cue.ready = true
        return true
    }

    /**
     * Pieza 2 (design H1.2): a declared engine failure retires the
     * oldest cue still waiting on its producer — it leaves the hold
     * unpublished; what the session record keeps of it is the
     * caller's business, not the policy's. Returns false when no
     * cue is waiting.
     */
    fun dropOldestPending(): Boolean {
        return retireOldestPending() != null
    }

    /**
     * The retiring half of [dropOldestPending], handing the
     * caller the cue's held text — for a cue that never completed,
     * the original sentence — so the session record can keep it
     * (design H1.2: the record keeps the cue with its original
     * text; the display never sees it). Returns null when no cue
     * is waiting.
     */
    fun retireOldestPending(): String? {
        val cue = held.firstOrNull { !it.ready } ?: return null
        held.remove(cue)
        return cue.text
    }

    /**
     * The cues to publish at [nowMs], in close order, removed from
     * the hold. Stops at the first cue that is not ready or whose
     * delay has not expired: nothing behind it may pass it.
     */
    fun dueCues(nowMs: Long): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val head = held.firstOrNull() ?: break
            if (!head.ready || nowMs - head.closedAtMs < delayMs) break
            out.add(head.text)
            held.removeFirst()
        }
        return out
    }

    /**
     * The instant the head cue becomes publishable, or null when
     * nothing is held or the head is still waiting on its producer
     * (its completion, not the clock, is what the caller waits for
     * then). The service schedules its drain from this.
     */
    fun nextWakeAtMs(): Long? {
        val head = held.firstOrNull() ?: return null
        if (!head.ready) return null
        return head.closedAtMs + delayMs
    }

    /** Cues currently held, published or not yet due. */
    fun pendingCount(): Int = held.size

    /** Drops every held cue (session stop). */
    fun clear() {
        held.clear()
    }
}
