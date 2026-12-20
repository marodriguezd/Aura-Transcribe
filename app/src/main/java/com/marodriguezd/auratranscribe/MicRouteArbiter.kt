package com.marodriguezd.auratranscribe

/**
 * Who holds the microphone route, and who may undo it — the
 * ownership policy behind [AudioDeviceManager], extracted as its
 * own component under the progressive-extraction norm (AGENTS
 * §18; tanda C M8, 2026-12-20).
 *
 * Until now the route was a process-global with no owner: any
 * surface's release restored the audio mode and cleared the
 * communication device unconditionally, even mid-capture of
 * another surface. The arbiter is the fix's whole policy, kept
 * pure so it is JVM-testable: holders are opaque tokens compared
 * by identity (a capture bridge passes itself); the first holder
 * applies the routing, a later acquirer only registers, and the
 * routing is restored exactly when the last holder releases. A
 * release by a non-holder is a no-op, so a surface that never
 * acquired can no longer tear down a route it does not own.
 */
class MicRouteArbiter {

    private val holders = LinkedHashSet<Any>()

    /**
     * Registers [owner] as a route holder. Returns true when the
     * caller is the first holder and must apply the routing;
     * false when the route is already held (the first holder's
     * routing stands) or the owner already held it.
     */
    @Synchronized
    fun acquire(owner: Any): Boolean {
        val wasEmpty = holders.isEmpty()
        holders.add(owner)
        return wasEmpty
    }

    /**
     * Drops [owner]'s hold. Returns true when that was the last
     * hold and the caller must restore the routing; false when
     * other holders remain or the owner held nothing.
     */
    @Synchronized
    fun release(owner: Any): Boolean {
        if (!holders.remove(owner)) return false
        return holders.isEmpty()
    }

    /** Moves a hold from one owner to another (the pre-warm
     *  takeover: a real acquirer replaces the speculative hold
     *  and re-routes with its own preference). */
    @Synchronized
    fun replaceHolder(old: Any, new: Any) {
        if (holders.remove(old)) holders.add(new)
    }

    @Synchronized
    fun isHeld(): Boolean = holders.isNotEmpty()

    @Synchronized
    fun isHeldBy(owner: Any): Boolean = holders.contains(owner)

    @Synchronized
    fun holdersCount(): Int = holders.size
}
