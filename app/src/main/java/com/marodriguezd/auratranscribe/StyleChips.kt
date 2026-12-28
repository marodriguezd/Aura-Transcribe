package com.marodriguezd.auratranscribe

import java.util.Collections

/**
 * Pure decision logic for the refinement-style chip row — Formal,
 * Casual, Very casual, Excited, Custom — shared by the post-processing
 * settings screen and the first-run style step that follows the pack
 * choice. The row is deliberately missing a chip for the shipped
 * default template: that template is the implicit base (it applies
 * when no style was ever chosen and the first-run step is skipped)
 * and the seed that lives inside Custom, where it shows in the
 * editor and every new custom profile is born from it.
 *
 * Where no explicit choice exists yet, Casual is the preselected
 * chip (Wispr Flow's posture): continuing untouched leaves Casual as
 * the active profile. An explicit choice — a built-in preset or a
 * custom profile — is always respected as-is.
 */
object StyleChips {

    /** Chip tag for the custom-profiles entry; never a profile id. */
    const val CUSTOM_TAG = "custom"

    /** The chip tags in display order. */
    @JvmField
    val TAGS: List<String> = Collections.unmodifiableList(
        listOf(
            PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
            PromptProfiles.VERY_CASUAL_ID, PromptProfiles.EXCITED_ID, CUSTOM_TAG,
        ),
    )

    @JvmStatic
    fun isCustomTag(tag: String?): Boolean = CUSTOM_TAG == tag

    /**
     * The chip representing a profile id: the id itself for the four
     * style presets, [CUSTOM_TAG] for a user profile, and null for the
     * implicit default base, which has no chip.
     */
    @JvmStatic
    fun chipForProfile(profileId: String?): String? {
        if (PromptProfiles.FORMAL_ID == profileId ||
            PromptProfiles.CASUAL_ID == profileId ||
            PromptProfiles.VERY_CASUAL_ID == profileId ||
            PromptProfiles.EXCITED_ID == profileId
        ) {
            return profileId
        }
        if (profileId != null && !PromptProfiles.isBuiltInId(profileId)) return CUSTOM_TAG
        return null
    }

    /**
     * The chip to preselect for an active profile: its own chip, or
     * Casual when the active id is still the implicit default base — the
     * state that means no explicit choice has been made yet.
     */
    @JvmStatic
    fun preselectedChip(activeProfileId: String?): String =
        chipForProfile(activeProfileId) ?: PromptProfiles.CASUAL_ID

    /**
     * The profile the settings screen should hold as its selection on
     * load: the active profile, except that the implicit default base
     * (no explicit choice yet) becomes Casual, the preselected chip,
     * so saving the screen untouched leaves Casual active.
     */
    @JvmStatic
    fun initialSelection(activeProfileId: String?): String? =
        if (PromptProfiles.DEFAULT_ID == activeProfileId) {
            PromptProfiles.CASUAL_ID
        } else {
            activeProfileId
        }

    /** Whether checking a chip unfolds the custom-profile management. */
    @JvmStatic
    fun showsCustomManagement(chipTag: String?): Boolean = CUSTOM_TAG == chipTag

    /**
     * The profile the prompt editor should select when the user opens
     * Custom: the current selection when it already is a custom
     * profile, the first custom profile when one exists, or the
     * default template — Custom opens on the template, the seed every
     * custom profile is born from.
     */
    @JvmStatic
    fun customEntrySelection(selectedId: String?, profileIds: List<String>?): String {
        if (selectedId != null && !PromptProfiles.isBuiltInId(selectedId)) return selectedId
        if (profileIds != null) {
            for (id in profileIds) {
                if (!PromptProfiles.isBuiltInId(id)) return id
            }
        }
        return PromptProfiles.DEFAULT_ID
    }

    /**
     * The profile the prompt editor selects when it opens. The plain
     * [initialSelection] governs, with two entries the Style screen's
     * cards add: an explicit request for a profile that still exists
     * (a card's Edit action) wins outright, and a request to open
     * Custom (the new-profile entry below the card stack) lands
     * where checking the Custom chip lands. An unknown request is
     * ignored, never an error — the editor then opens exactly as it
     * always has from Settings.
     */
    @JvmStatic
    fun editorEntrySelection(
        activeProfileId: String?,
        requestedId: String?,
        openCustom: Boolean,
        profileIds: List<String>?,
    ): String? {
        if (requestedId != null && profileIds != null && profileIds.contains(requestedId)) {
            return requestedId
        }
        val initial = initialSelection(activeProfileId)
        if (openCustom) return customEntrySelection(initial, profileIds)
        return initial
    }

    /**
     * The profile the first-run style step activates. Skipping keeps
     * the implicit default base. Continuing applies the checked chip:
     * an untouched row means the preselected Casual, and the Custom
     * chip means the default template as-is — no custom profile
     * exists yet to activate; it can be written later in Settings,
     * where Custom opens on that same template.
     */
    @JvmStatic
    fun firstRunProfile(chipTag: String?, skipped: Boolean): String {
        if (skipped) return PromptProfiles.DEFAULT_ID
        if (chipTag == null) return PromptProfiles.CASUAL_ID
        if (CUSTOM_TAG == chipTag) return PromptProfiles.DEFAULT_ID
        return chipTag
    }
}
