package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pieza 1 of the live-subtitle line (grill S1/S4/S5): the hold
 * policy behind the subtitle service — a closed sentence is
 * published whole, only after its delay, strictly in close order,
 * and a partial is never published at all.
 */
class SubtitleHoldPolicyTest {

    private fun policy(delayMs: Long = 1_200L) = SubtitleHoldPolicy(delayMs)

    @Test
    fun aFinalIsHeldUntilItsDelayExpires() {
        val policy = policy()
        policy.onFinal("Primera frase.", closedAtMs = 1_000L)
        assertEquals(1, policy.pendingCount())
        assertTrue(policy.dueCues(1_000L).isEmpty())
        assertTrue(policy.dueCues(2_199L).isEmpty())
        assertEquals(listOf("Primera frase."), policy.dueCues(2_200L))
        assertEquals(0, policy.pendingCount())
    }

    @Test
    fun partialsAreNeverPublished() {
        val policy = policy()
        policy.onPartial("Primera", atMs = 100L)
        policy.onPartial("Primera frase", atMs = 500L)
        policy.onPartial("Primera frase.", atMs = 900L)
        assertEquals(0, policy.pendingCount())
        assertTrue(policy.dueCues(60_000L).isEmpty())
        assertNull(policy.nextWakeAtMs())
    }

    @Test
    fun severalFinalsPublishInCloseOrderAsTheirDelaysExpire() {
        val policy = policy()
        policy.onFinal("Uno.", closedAtMs = 0L)
        policy.onFinal("Dos.", closedAtMs = 400L)
        policy.onFinal("Tres.", closedAtMs = 900L)
        assertEquals(listOf("Uno."), policy.dueCues(1_200L))
        assertTrue(policy.dueCues(1_599L).isEmpty())
        assertEquals(listOf("Dos.", "Tres."), policy.dueCues(2_100L))
        assertEquals(0, policy.pendingCount())
    }

    @Test
    fun aPublishedSnapshotCarriesNoPartialTail() {
        val policy = policy()
        policy.onPartial("Hola", atMs = 100L)
        policy.onFinal("Hola, mundo.", closedAtMs = 200L)
        policy.onPartial("La siguiente fra", atMs = 300L)
        policy.onFinal("La siguiente frase.", closedAtMs = 400L)
        assertEquals(
            listOf("Hola, mundo.", "La siguiente frase."),
            policy.dueCues(10_000L),
        )
    }

    @Test
    fun anUnreadyHeadBlocksEverythingBehindIt() {
        // Pieza 2's seat: a cue closed unready (its translation is
        // still in flight) holds the whole queue — publication is
        // strictly in close order, so a later ready cue never
        // overtakes it, however long its own delay has expired.
        val policy = policy()
        policy.onFinal("Original uno.", closedAtMs = 0L, ready = false)
        policy.onFinal("Dos.", closedAtMs = 100L)
        assertTrue(policy.dueCues(60_000L).isEmpty())
        assertNull(policy.nextWakeAtMs())
        assertTrue(policy.completeOldestPending("Traducida uno."))
        assertEquals(
            listOf("Traducida uno.", "Dos."),
            policy.dueCues(60_000L),
        )
    }

    @Test
    fun completingOrDroppingWithoutAPendingCueIsAReportedNoOp() {
        val policy = policy()
        policy.onFinal("Uno.", closedAtMs = 0L)
        assertFalse(policy.completeOldestPending("Nada."))
        assertFalse(policy.dropOldestPending())
        assertEquals(listOf("Uno."), policy.dueCues(1_200L))
    }

    @Test
    fun aDroppedPendingCueUnblocksTheQueue() {
        val policy = policy()
        policy.onFinal("Original.", closedAtMs = 0L, ready = false)
        policy.onFinal("Dos.", closedAtMs = 100L)
        assertTrue(policy.dropOldestPending())
        assertEquals(listOf("Dos."), policy.dueCues(60_000L))
    }

    @Test
    fun nextWakeIsTheHeadCuesDelayExpiry() {
        val policy = policy()
        assertNull(policy.nextWakeAtMs())
        policy.onFinal("Uno.", closedAtMs = 300L)
        policy.onFinal("Dos.", closedAtMs = 500L)
        assertEquals(1_500L, policy.nextWakeAtMs())
        policy.dueCues(1_500L)
        assertEquals(1_700L, policy.nextWakeAtMs())
    }

    @Test
    fun clearDropsEveryHeldCue() {
        val policy = policy()
        policy.onFinal("Uno.", closedAtMs = 0L)
        policy.onFinal("Dos.", closedAtMs = 0L, ready = false)
        policy.clear()
        assertEquals(0, policy.pendingCount())
        assertTrue(policy.dueCues(60_000L).isEmpty())
        assertNull(policy.nextWakeAtMs())
    }
}
