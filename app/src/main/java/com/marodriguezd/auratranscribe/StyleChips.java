package com.marodriguezd.auratranscribe;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pure decision logic for the refinement-style chip row — Formal,
 * Casual, Very casual, Custom — shared by the post-processing
 * settings screen and the first-run style step that follows the pack
 * choice. The row is deliberately missing a chip for the shipped
 * default template: that template is the implicit base (it applies
 * when no style was ever chosen and the first-run step is skipped)
 * and the seed that lives inside Custom, where it shows in the
 * editor and every new custom profile is born from it.
 *
 * <p>Where no explicit choice exists yet, Casual is the preselected
 * chip (Wispr Flow's posture): continuing untouched leaves Casual as
 * the active profile. An explicit choice — a built-in preset or a
 * custom profile — is always respected as-is.
 */
public final class StyleChips {

    /** Chip tag for the custom-profiles entry; never a profile id. */
    public static final String CUSTOM_TAG = "custom";

    /** The chip tags in display order. */
    public static final List<String> TAGS = Collections.unmodifiableList(Arrays.asList(
            PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
            PromptProfiles.VERY_CASUAL_ID, CUSTOM_TAG));

    private StyleChips() { }

    public static boolean isCustomTag(String tag) {
        return CUSTOM_TAG.equals(tag);
    }

    /**
     * The chip representing a profile id: the id itself for the three
     * style presets, {@link #CUSTOM_TAG} for a user profile, and null
     * for the implicit default base, which has no chip.
     */
    public static String chipForProfile(String profileId) {
        if (PromptProfiles.FORMAL_ID.equals(profileId)
                || PromptProfiles.CASUAL_ID.equals(profileId)
                || PromptProfiles.VERY_CASUAL_ID.equals(profileId)) {
            return profileId;
        }
        if (profileId != null && !PromptProfiles.isBuiltInId(profileId)) return CUSTOM_TAG;
        return null;
    }

    /**
     * The chip to preselect for an active profile: its own chip, or
     * Casual when the active id is still the implicit default base —
     * the state that means no explicit choice has been made yet.
     */
    public static String preselectedChip(String activeProfileId) {
        String chip = chipForProfile(activeProfileId);
        return chip != null ? chip : PromptProfiles.CASUAL_ID;
    }

    /**
     * The profile the settings screen should hold as its selection on
     * load: the active profile, except that the implicit default base
     * (no explicit choice yet) becomes Casual, the preselected chip,
     * so saving the screen untouched leaves Casual active.
     */
    public static String initialSelection(String activeProfileId) {
        return PromptProfiles.DEFAULT_ID.equals(activeProfileId)
                ? PromptProfiles.CASUAL_ID : activeProfileId;
    }

    /** Whether checking a chip unfolds the custom-profile management. */
    public static boolean showsCustomManagement(String chipTag) {
        return CUSTOM_TAG.equals(chipTag);
    }

    /**
     * The profile the prompt editor should select when the user opens
     * Custom: the current selection when it already is a custom
     * profile, the first custom profile when one exists, or the
     * default template — Custom opens on the template, the seed every
     * custom profile is born from.
     */
    public static String customEntrySelection(String selectedId, List<String> profileIds) {
        if (selectedId != null && !PromptProfiles.isBuiltInId(selectedId)) return selectedId;
        if (profileIds != null) {
            for (String id : profileIds) {
                if (!PromptProfiles.isBuiltInId(id)) return id;
            }
        }
        return PromptProfiles.DEFAULT_ID;
    }

    /**
     * The profile the first-run style step activates. Skipping keeps
     * the implicit default base. Continuing applies the checked chip:
     * an untouched row means the preselected Casual, and the Custom
     * chip means the default template as-is — no custom profile
     * exists yet to activate; it can be written later in Settings,
     * where Custom opens on that same template.
     */
    public static String firstRunProfile(String chipTag, boolean skipped) {
        if (skipped) return PromptProfiles.DEFAULT_ID;
        if (chipTag == null) return PromptProfiles.CASUAL_ID;
        if (CUSTOM_TAG.equals(chipTag)) return PromptProfiles.DEFAULT_ID;
        return chipTag;
    }
}
