package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pieza 2 of the live-subtitle line (grill S3/T2/T3; design §2 as
 * corrected by H1): the hold policy under the translation regime.
 * A final closes UNREADY — its translation is in flight — and the
 * policy publishes it only when the translation completes it, with
 * the translated text, never the original. Past the delay plus
 * its grace the cue stays held: grace expiry is not a failure.
 * Only a declared engine failure retires a cue, and the retire
 * hands the caller the original text for the session record.
 *
 * These are policy assertions. The service paths that drive the
 * policy (the three "never the original" call sites in
 * LiveSubtitleService) have no JVM harness in this project; their
 * behaviour is discipline, review and the device pass — see the
 * PR body (M6).
 */
class SubtitleHoldTranslationTest {

    private fun policy(delayMs: Long = 1_200L) = SubtitleHoldPolicy(delayMs)

    @Test
    fun anUnreadyCueIsNotPublishedPastItsGrace() {
        // Delay 1 200 ms + grace 1 500 ms = 2 700 ms: at the grace
        // expiry and far beyond it the cue is still held (H1 — the
        // cue publishes when the translation lands, not when a
        // timer runs out), and no wake is armed for it.
        val policy = policy()
        policy.onFinal("Frase original.", closedAtMs = 0L, ready = false)
        assertTrue(policy.dueCues(2_700L).isEmpty())
        assertTrue(policy.dueCues(60_000L).isEmpty())
        assertTrue(policy.dueCues(3_600_000L).isEmpty())
        assertNull(policy.nextWakeAtMs())
        assertEquals(1, policy.pendingCount())
    }

    @Test
    fun whenTheTranslationLandsThePublishedTextIsTheTranslation() {
        val policy = policy()
        policy.onFinal("Frase original.", closedAtMs = 0L, ready = false)
        assertTrue(policy.completeOldestPending("Translated sentence."))
        // The delay had long expired while the translation was in
        // flight: the cue publishes at once, with the translated
        // text — the original never appears in any due list.
        assertEquals(listOf("Translated sentence."), policy.dueCues(60_000L))
        assertEquals(0, policy.pendingCount())
    }

    @Test
    fun aDeclaredFailureRetiresTheCueAndHandsBackTheOriginal() {
        // H1.2: the cue leaves the hold unpublished; the retire
        // returns its original text so the session record can keep
        // the cue with its own words and time.
        val policy = policy()
        policy.onFinal("Frase original.", closedAtMs = 0L, ready = false)
        policy.onFinal("Segunda frase.", closedAtMs = 100L, ready = false)
        assertEquals("Frase original.", policy.retireOldestPending())
        assertTrue(policy.dueCues(60_000L).isEmpty())
        assertEquals(1, policy.pendingCount())
    }

    @Test
    fun completionsLandOnTheOldestPendingCueOnly() {
        // Publication is strictly in close order (M4): completing
        // always settles the OLDEST waiting cue, so a translation
        // can never jump its cue ahead of an earlier one.
        val policy = policy()
        policy.onFinal("Uno original.", closedAtMs = 0L, ready = false)
        policy.onFinal("Dos original.", closedAtMs = 100L, ready = false)
        assertTrue(policy.completeOldestPending("One translated."))
        // The completed head publishes at once — its delay expired
        // while its translation was in flight; the second cue
        // stays held, unpublished, behind it.
        assertEquals(listOf("One translated."), policy.dueCues(60_000L))
        assertTrue(policy.completeOldestPending("Two translated."))
        assertEquals(listOf("Two translated."), policy.dueCues(60_000L))
    }

    @Test
    fun theStopDrainKeepsEveryCueInCloseOrderWithItsRightText() {
        // The service's session-stop sequence: publish what is due
        // (ready cues with the text they would have shown), then
        // retire what is still waiting (unready cues with their
        // originals) — every closed sentence reaches the record,
        // in close order.
        val policy = policy()
        policy.onFinal("Uno original.", closedAtMs = 0L, ready = false)
        policy.onFinal("Dos.", closedAtMs = 100L)
        policy.onFinal("Tres original.", closedAtMs = 200L, ready = false)
        assertTrue(policy.completeOldestPending("One translated."))

        val record = mutableListOf<String>()
        while (true) {
            val due = policy.dueCues(Long.MAX_VALUE)
            if (due.isNotEmpty()) {
                record += due
                continue
            }
            record += policy.retireOldestPending() ?: break
        }
        assertEquals(
            listOf("One translated.", "Dos.", "Tres original."),
            record,
        )
        assertEquals(0, policy.pendingCount())
    }

    @Test
    fun aRetiredCueNeverPublishes() {
        val policy = policy()
        policy.onFinal("Frase original.", closedAtMs = 0L, ready = false)
        assertEquals("Frase original.", policy.retireOldestPending())
        // Even a late completion finds nothing to complete, and no
        // due list ever carries the retired cue.
        assertFalse(policy.completeOldestPending("Late translation."))
        assertTrue(policy.dueCues(Long.MAX_VALUE).isEmpty())
        assertEquals(0, policy.pendingCount())
    }
}
