package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The microphone route's ownership policy (tanda C M8): the
 * first holder routes, the last release restores, and a release
 * from an owner that holds nothing tears nothing down.
 */
class MicRouteArbiterTest {

    private val surfaceA = Any()
    private val surfaceB = Any()
    private val prewarm = Any()

    @Test
    fun theFirstAcquireRoutesAndLaterOnesOnlyRegister() {
        val arbiter = MicRouteArbiter()
        assertTrue(arbiter.acquire(surfaceA))
        assertFalse(arbiter.acquire(surfaceB))
        assertEquals(2, arbiter.holdersCount())
    }

    @Test
    fun onlyTheLastReleaseRestores() {
        val arbiter = MicRouteArbiter()
        arbiter.acquire(surfaceA)
        arbiter.acquire(surfaceB)
        assertFalse(arbiter.release(surfaceA))
        assertTrue(arbiter.isHeld())
        assertTrue(arbiter.release(surfaceB))
        assertFalse(arbiter.isHeld())
    }

    @Test
    fun aReleaseFromANonHolderIsANoOp() {
        val arbiter = MicRouteArbiter()
        arbiter.acquire(surfaceA)
        assertFalse(arbiter.release(surfaceB))
        assertTrue(arbiter.isHeldBy(surfaceA))
        assertEquals(1, arbiter.holdersCount())
    }

    @Test
    fun acquiringTwiceIsOneHold() {
        val arbiter = MicRouteArbiter()
        assertTrue(arbiter.acquire(surfaceA))
        assertFalse(arbiter.acquire(surfaceA))
        assertTrue(arbiter.release(surfaceA))
        assertFalse(arbiter.isHeld())
    }

    @Test
    fun replaceHolderMovesTheHold() {
        val arbiter = MicRouteArbiter()
        arbiter.acquire(prewarm)
        arbiter.replaceHolder(prewarm, surfaceA)
        assertFalse(arbiter.isHeldBy(prewarm))
        assertTrue(arbiter.isHeldBy(surfaceA))
        // The pre-warm's later cancel finds nothing of its own.
        assertFalse(arbiter.release(prewarm))
        assertTrue(arbiter.release(surfaceA))
    }

    @Test
    fun replaceHolderWithoutAHoldChangesNothing() {
        val arbiter = MicRouteArbiter()
        arbiter.replaceHolder(prewarm, surfaceA)
        assertFalse(arbiter.isHeld())
    }
}
