package com.marodriguezd.auratranscribe.ui.ime

import com.marodriguezd.auratranscribe.PromptProfiles
import com.marodriguezd.auratranscribe.StyleChips

/**
 * Pure derivation behind the IME panel's register selector
 * (Miguel's proposal of 19 Dec 2026, built 20 Dec): four chips —
 * Formal, Casual, Very casual, Excited — centred in the panel,
 * writing the same active prompt profile the Style screen's chips
 * write (`SettingsManager.setActivePromptProfileId`), and dimmed
 * while AI Fix is off, since a register only shapes the refinement.
 */
object ImeRegisterSelector {

    /** The four registers, in display order. */
    val REGISTERS: List<String> = listOf(
        PromptProfiles.FORMAL_ID,
        PromptProfiles.CASUAL_ID,
        PromptProfiles.VERY_CASUAL_ID,
        PromptProfiles.EXCITED_ID,
    )

    /**
     * The chip the selector shows as selected for an active profile
     * id: the profile's own chip under the house preselection rule
     * (the implicit default base reads as Casual, as on the Style
     * screen), or null when the active profile is a custom one —
     * none of the four is then the user's register, and tapping a
     * chip is what leaves the custom profile behind.
     */
    fun selectedChip(activeProfileId: String?): String? =
        StyleChips.preselectedChip(activeProfileId).takeIf { it in REGISTERS }

    /** The selector takes taps only while AI Fix is on and its
     *  switch has synced; otherwise it renders dimmed. */
    fun isEnabled(ppChecked: Boolean, ppEnabled: Boolean): Boolean =
        ppChecked && ppEnabled
}
