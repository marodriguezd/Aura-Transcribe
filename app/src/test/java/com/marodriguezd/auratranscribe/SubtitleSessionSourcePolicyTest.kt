package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pieza 3 of the live-subtitle line (grill S7): the session
 * source policy — the first confident resolution fixes the
 * session's translation source, later detections never
 * overwrite it, and a sustained deviation (two consecutive
 * confident finals in another language) fires the one-time
 * notice. These tests are the assertions that would fall if
 * the source were overwritten again or the notice repeated.
 */
class SubtitleSessionSourcePolicyTest {

    private fun policy() = SubtitleSessionSourcePolicy()

    @Test
    fun theFirstConfidentResolutionFixesTheSessionSource() {
        val policy = policy()
        val observation = policy.observe("es", confident = true)
        assertEquals("es", observation.sourceToUse)
        assertFalse(observation.fireNotice)
        assertEquals("es", policy.fixedSource)
    }

    @Test
    fun aNonConfidentResolutionDoesNotFixTheSource() {
        val policy = policy()
        // No resolution at all.
        assertNull(policy.observe(null, confident = false).sourceToUse)
        // The session-memory fallback only echoes the code in
        // force: it passes through but fixes nothing.
        assertEquals("es", policy.observe("es", confident = false).sourceToUse)
        assertNull(policy.fixedSource)
    }

    @Test
    fun theFixingObservationItselfNeverCountsAsADeviation() {
        val policy = policy()
        // The first confident code fixes — it is not compared
        // against anything.
        assertFalse(policy.observe("en", confident = true).fireNotice)
        assertEquals("en", policy.fixedSource)
    }

    @Test
    fun laterDetectionsNeverOverwriteTheFixedSource() {
        val policy = policy()
        policy.observe("es", confident = true)
        assertEquals("es", policy.observe("en", confident = true).sourceToUse)
        assertEquals("es", policy.observe("fr", confident = true).sourceToUse)
        assertEquals("es", policy.fixedSource)
    }

    @Test
    fun oneDeviatingFinalDoesNotFireTheNotice() {
        val policy = policy()
        policy.observe("es", confident = true)
        assertFalse(policy.observe("en", confident = true).fireNotice)
        assertFalse(policy.hasFiredNotice())
    }

    @Test
    fun twoConsecutiveDeviatingFinalsFireTheNoticeExactlyOnce() {
        val policy = policy()
        policy.observe("es", confident = true)
        assertFalse(policy.observe("en", confident = true).fireNotice)
        assertTrue(policy.observe("en", confident = true).fireNotice)
        // The session is told once: later deviations, in any
        // language, never fire it again.
        assertFalse(policy.observe("en", confident = true).fireNotice)
        assertFalse(policy.observe("fr", confident = true).fireNotice)
        assertFalse(policy.observe("fr", confident = true).fireNotice)
        assertTrue(policy.hasFiredNotice())
    }

    @Test
    fun aFinalBackInTheSessionLanguageResetsTheDeviationCount() {
        val policy = policy()
        policy.observe("es", confident = true)
        assertFalse(policy.observe("en", confident = true).fireNotice)
        // Back in the session language: the run is broken, so
        // the next single deviation starts the count again.
        assertFalse(policy.observe("es", confident = true).fireNotice)
        assertFalse(policy.observe("en", confident = true).fireNotice)
        assertTrue(policy.observe("en", confident = true).fireNotice)
    }

    @Test
    fun aNonConfidentFinalNeitherCountsNorResets() {
        val policy = policy()
        policy.observe("es", confident = true)
        assertFalse(policy.observe("en", confident = true).fireNotice)
        // An unresolved final in between: not a deviation, and
        // not a return to the session language either.
        assertFalse(policy.observe(null, confident = false).fireNotice)
        // A memory echo of the fixed code is not a confident
        // return: the count survives it too.
        assertFalse(policy.observe("es", confident = false).fireNotice)
        assertTrue(policy.observe("en", confident = true).fireNotice)
    }

    @Test
    fun aFreshPolicyStartsUnfixedAndSilent() {
        // The service re-creates the policy per session: a new
        // session can fix its own source and fire its own
        // notice.
        val policy = policy()
        assertNull(policy.fixedSource)
        assertFalse(policy.hasFiredNotice())
    }
}
