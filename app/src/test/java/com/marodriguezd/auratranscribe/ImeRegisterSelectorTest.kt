package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.ime.ImeRegisterSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The IME register selector's derivation: the selected chip is the
 * active profile's own under the house preselection rule, a custom
 * profile selects none of the four, and the row only takes taps
 * while AI Fix is on and synced.
 */
class ImeRegisterSelectorTest {

    @Test
    fun eachPresetSelectsItsOwnChip() {
        assertEquals(
            PromptProfiles.FORMAL_ID,
            ImeRegisterSelector.selectedChip(PromptProfiles.FORMAL_ID),
        )
        assertEquals(
            PromptProfiles.CASUAL_ID,
            ImeRegisterSelector.selectedChip(PromptProfiles.CASUAL_ID),
        )
        assertEquals(
            PromptProfiles.VERY_CASUAL_ID,
            ImeRegisterSelector.selectedChip(PromptProfiles.VERY_CASUAL_ID),
        )
        assertEquals(
            PromptProfiles.EXCITED_ID,
            ImeRegisterSelector.selectedChip(PromptProfiles.EXCITED_ID),
        )
    }

    @Test
    fun theImplicitDefaultReadsAsCasual() {
        assertEquals(
            PromptProfiles.CASUAL_ID,
            ImeRegisterSelector.selectedChip(PromptProfiles.DEFAULT_ID),
        )
        assertEquals(
            PromptProfiles.CASUAL_ID,
            ImeRegisterSelector.selectedChip(null),
        )
    }

    @Test
    fun aCustomProfileSelectsNoChip() {
        assertNull(ImeRegisterSelector.selectedChip("my-own-profile"))
    }

    @Test
    fun theRowIsEnabledOnlyWhenAiFixIsOnAndSynced() {
        assertTrue(ImeRegisterSelector.isEnabled(ppChecked = true, ppEnabled = true))
        assertFalse(ImeRegisterSelector.isEnabled(ppChecked = false, ppEnabled = true))
        assertFalse(ImeRegisterSelector.isEnabled(ppChecked = true, ppEnabled = false))
        assertFalse(ImeRegisterSelector.isEnabled(ppChecked = false, ppEnabled = false))
    }

    @Test
    fun theRegistersAreTheFourPresetsInOrder() {
        assertEquals(
            listOf(
                PromptProfiles.FORMAL_ID,
                PromptProfiles.CASUAL_ID,
                PromptProfiles.VERY_CASUAL_ID,
                PromptProfiles.EXCITED_ID,
            ),
            ImeRegisterSelector.REGISTERS,
        )
    }
}
