package com.marodriguezd.auratranscribe.trojan

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The seam contract for the standard variants (grill 2027-01-02):
 * in debug (and, by the byte-identical source file, release) the
 * recorder is inert — inactive, and its note entry points accept
 * and drop everything the surfaces report, so a normal build
 * records nothing at all. The Context-taking entry points are
 * pinned by the source itself (empty bodies, `null` returns) and
 * by the isolation gate's no-op purity rule
 * (`scripts/check_trojan_isolation.py`); this project runs no
 * Robolectric, so only the Context-free surface is exercised here.
 * The trojan build type is the only one whose half of the seam
 * does anything.
 */
class TrojanRecorderNoOpTest {

    @Test
    fun recorderIsInactive() {
        assertFalse(TrojanRecorder.isActive())
    }

    @Test
    fun notesAreAcceptedAndDropped() {
        // Neither may throw or retain anything: the surfaces call
        // them unconditionally in every variant.
        TrojanRecorder.noteRefinementVerdict("texto", "ACCEPTED")
        TrojanRecorder.noteRefinementVerdict(null, null)
        TrojanRecorder.noteRefinementCompleted(
            "entrada", "salida", "provider", "local", null, 1L)
        TrojanRecorder.noteRefinementCompleted(
            null, null, null, null, "error", 0L)
    }
}
