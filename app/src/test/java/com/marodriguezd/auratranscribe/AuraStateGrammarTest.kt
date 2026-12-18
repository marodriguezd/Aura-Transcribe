package com.marodriguezd.auratranscribe

import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.components.AuraStateAccent
import com.marodriguezd.auratranscribe.ui.components.AuraStateGeometry
import com.marodriguezd.auratranscribe.ui.components.AuraStateGrammar
import com.marodriguezd.auratranscribe.ui.components.AuraStateWordRegister
import com.marodriguezd.auratranscribe.ui.components.AuraWorkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DV-4 discrete-state grammar (visual phase V0): fixed slots,
 * cuts instead of motion, the word's register per state. The
 * load-bearing invariant is the geometry — the cancel and confirm
 * slots are reserved at the same size in every state, so no state
 * change can ever move a target.
 */
class AuraStateGrammarTest {

    @Test
    fun readyShowsNeitherActionAndStaysQuiet() {
        val presentation = AuraStateGrammar.presentation(AuraWorkState.READY)
        assertFalse(presentation.showsCancel)
        assertFalse(presentation.showsConfirm)
        assertEquals(AuraStateAccent.QUIET, presentation.accent)
        assertEquals(AuraStateWordRegister.QUIET, presentation.wordRegister)
    }

    @Test
    fun recordingShowsBothActionsAsProtagonist() {
        val presentation = AuraStateGrammar.presentation(AuraWorkState.RECORDING)
        assertTrue(presentation.showsCancel)
        assertTrue(presentation.showsConfirm)
        assertEquals(AuraStateAccent.PRIMARY, presentation.accent)
        assertEquals(AuraStateWordRegister.PROTAGONIST, presentation.wordRegister)
    }

    @Test
    fun refiningKeepsCancelAndStandsTheConfirmSlotEmpty() {
        // The DV-4 case: the discrete in-flight state enters and
        // leaves without the check moving — cancel stays, confirm
        // waits in its reserved slot.
        val presentation = AuraStateGrammar.presentation(AuraWorkState.REFINING)
        assertTrue(presentation.showsCancel)
        assertFalse(presentation.showsConfirm)
        assertEquals(AuraStateAccent.SECONDARY, presentation.accent)
        assertEquals(AuraStateWordRegister.PROTAGONIST, presentation.wordRegister)
    }

    @Test
    fun errorKeepsCancelInTheAmberRegister() {
        val presentation = AuraStateGrammar.presentation(AuraWorkState.ERROR)
        assertTrue(presentation.showsCancel)
        assertFalse(presentation.showsConfirm)
        assertEquals(AuraStateAccent.TERTIARY, presentation.accent)
        assertEquals(AuraStateWordRegister.PROTAGONIST, presentation.wordRegister)
    }

    @Test
    fun everyStateHasAPresentation() {
        for (state in AuraWorkState.entries) {
            AuraStateGrammar.presentation(state)
        }
    }

    @Test
    fun geometryIsTheFixedContract() {
        // The slots are the §12 minimum touch target, and the
        // panel never gets shorter than a slot, whatever the
        // state: these two numbers are what "the targets never
        // move" is made of.
        assertEquals(48.dp, AuraStateGeometry.ActionSlot)
        assertEquals(56.dp, AuraStateGeometry.PanelMinHeight)
        assertTrue(AuraStateGeometry.PanelMinHeight >= AuraStateGeometry.ActionSlot)
    }
}
