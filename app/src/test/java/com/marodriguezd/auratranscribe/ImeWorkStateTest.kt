package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.components.AuraWorkState
import com.marodriguezd.auratranscribe.ui.ime.ImeUiState
import com.marodriguezd.auratranscribe.ui.ime.statePanelVisible
import com.marodriguezd.auratranscribe.ui.ime.workState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The IME's half of the visual phase's state grammar (V6 · IME,
 * DV-4): the snapshot → [AuraWorkState] mapping and the grown
 * panel's visibility rule, as pure data. The grammar's ERROR
 * register is intentionally unmapped — [ImeUiState] carries no
 * problem bit and the record surface's disabled flag cannot tell
 * an engine problem from its transient "Waiting" (see
 * `ImeWorkState.kt`) — so these tests also pin that a disabled,
 * idle snapshot stays READY instead of inventing an error.
 */
class ImeWorkStateTest {

    private fun state(
        recording: Boolean = false,
        resultPending: Boolean = false,
        recordEnabled: Boolean = true,
    ) = ImeUiState(
        statusText = "",
        hintText = "",
        recording = recording,
        resultPending = resultPending,
        recordEnabled = recordEnabled,
        partialText = "",
        ppChecked = false,
        ppEnabled = false,
        headsetIcon = false,
        register = null,
    )

    @Test
    fun aLiveDictationIsRecording() {
        assertEquals(AuraWorkState.RECORDING, state(recording = true).workState())
    }

    @Test
    fun aResultInFlightIsRefining() {
        assertEquals(AuraWorkState.REFINING, state(resultPending = true).workState())
    }

    @Test
    fun recordingOutranksAPendingResult() {
        // The service never pushes both, but the mapping's order
        // is the surface's truth: a live microphone is the state
        // the user is in, whatever is still queued behind it.
        assertEquals(
            AuraWorkState.RECORDING,
            state(recording = true, resultPending = true).workState(),
        )
    }

    @Test
    fun restIsReady() {
        assertEquals(AuraWorkState.READY, state().workState())
        assertEquals(AuraWorkState.READY, ImeUiState.INITIAL.workState())
    }

    @Test
    fun aDisabledIdleSnapshotIsNotInventedAsAnError() {
        // The problem line and the engine's transient "Waiting"
        // share this field shape; neither may grow the panel or
        // take the grammar's amber register from the snapshot
        // alone.
        val disabled = state(recordEnabled = false)
        assertEquals(AuraWorkState.READY, disabled.workState())
        assertFalse(disabled.statePanelVisible)
    }

    @Test
    fun thePanelIsVisibleExactlyWhileCancelIs() {
        // The panel carries the cancel action now; its stage rule
        // is the cancel rule the surface has always had, over the
        // whole snapshot space the service can push.
        for (recording in listOf(false, true)) {
            for (pending in listOf(false, true)) {
                for (enabled in listOf(false, true)) {
                    val snapshot = state(
                        recording = recording,
                        resultPending = pending,
                        recordEnabled = enabled,
                    )
                    assertEquals(
                        "recording=$recording pending=$pending enabled=$enabled",
                        snapshot.cancelVisible,
                        snapshot.statePanelVisible,
                    )
                }
            }
        }
        assertTrue(state(recording = true).statePanelVisible)
        assertTrue(state(resultPending = true).statePanelVisible)
        assertFalse(state().statePanelVisible)
    }

    @Test
    fun theScreenIsHeldWhileWorkingAndReleasedAtRest() {
        // The input view's keepScreenOn consumes this same
        // predicate (ImeComposeHost.pushState), so this table is
        // the keep-screen rule: the screen is held while a
        // dictation is live or a result is in flight — the
        // processing stretch the recording-only rule used to leave
        // uncovered, free to sleep mid-refinement — and released
        // at rest, whether the rest wears a problem line or not.
        assertTrue(state(recording = true).statePanelVisible)
        assertTrue(state(resultPending = true).statePanelVisible)
        assertFalse(state().statePanelVisible)
        assertFalse(state(recordEnabled = false).statePanelVisible)
    }
}
