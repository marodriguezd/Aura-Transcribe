package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure tests for the refinement-style chip row ({@link StyleChips}):
 * the five Wispr-style tags, the Custom fold, the Casual preselection
 * where no explicit choice exists yet, and the first-run outcomes.
 * The settings screen persists the held selection through the same
 * save path the profile dropdown always used, so the profile these
 * decisions land on is the one that becomes active.
 */
public class StyleChipsTest {

    private static final String CUSTOM_ID = "My style";
    private static final List<String> NO_CUSTOMS = Arrays.asList(
            PromptProfiles.DEFAULT_ID, PromptProfiles.FORMAL_ID,
            PromptProfiles.CASUAL_ID, PromptProfiles.VERY_CASUAL_ID,
            PromptProfiles.EXCITED_ID);
    private static final List<String> WITH_CUSTOMS = Arrays.asList(
            PromptProfiles.DEFAULT_ID, PromptProfiles.FORMAL_ID,
            PromptProfiles.CASUAL_ID, PromptProfiles.VERY_CASUAL_ID,
            PromptProfiles.EXCITED_ID, CUSTOM_ID, "Work notes");

    @Test
    public void theRowIsExactlyTheFiveTagsInOrder() {
        assertEquals(Arrays.asList(
                PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
                PromptProfiles.VERY_CASUAL_ID, PromptProfiles.EXCITED_ID,
                StyleChips.CUSTOM_TAG),
                StyleChips.TAGS);
    }

    @Test
    public void chipForProfileMapsPresetsAndCustoms() {
        assertEquals(PromptProfiles.FORMAL_ID,
                StyleChips.chipForProfile(PromptProfiles.FORMAL_ID));
        assertEquals(PromptProfiles.CASUAL_ID,
                StyleChips.chipForProfile(PromptProfiles.CASUAL_ID));
        assertEquals(PromptProfiles.VERY_CASUAL_ID,
                StyleChips.chipForProfile(PromptProfiles.VERY_CASUAL_ID));
        assertEquals(PromptProfiles.EXCITED_ID,
                StyleChips.chipForProfile(PromptProfiles.EXCITED_ID));
        assertEquals(StyleChips.CUSTOM_TAG, StyleChips.chipForProfile(CUSTOM_ID));
    }

    @Test
    public void theDefaultTemplateHasNoChip() {
        assertNull(StyleChips.chipForProfile(PromptProfiles.DEFAULT_ID));
        assertNull(StyleChips.chipForProfile(null));
    }

    @Test
    public void noExplicitChoicePreselectsCasual() {
        assertEquals(PromptProfiles.CASUAL_ID,
                StyleChips.preselectedChip(PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.CASUAL_ID,
                StyleChips.initialSelection(PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void anExplicitChoiceIsRespectedAsIs() {
        assertEquals(PromptProfiles.FORMAL_ID,
                StyleChips.preselectedChip(PromptProfiles.FORMAL_ID));
        assertEquals(PromptProfiles.VERY_CASUAL_ID,
                StyleChips.preselectedChip(PromptProfiles.VERY_CASUAL_ID));
        assertEquals(PromptProfiles.EXCITED_ID,
                StyleChips.preselectedChip(PromptProfiles.EXCITED_ID));
        assertEquals(StyleChips.CUSTOM_TAG, StyleChips.preselectedChip(CUSTOM_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                StyleChips.initialSelection(PromptProfiles.FORMAL_ID));
        assertEquals(PromptProfiles.EXCITED_ID,
                StyleChips.initialSelection(PromptProfiles.EXCITED_ID));
        assertEquals(CUSTOM_ID, StyleChips.initialSelection(CUSTOM_ID));
    }

    @Test
    public void onlyTheCustomChipUnfoldsTheManagement() {
        assertTrue(StyleChips.showsCustomManagement(StyleChips.CUSTOM_TAG));
        assertFalse(StyleChips.showsCustomManagement(PromptProfiles.FORMAL_ID));
        assertFalse(StyleChips.showsCustomManagement(PromptProfiles.CASUAL_ID));
        assertFalse(StyleChips.showsCustomManagement(PromptProfiles.VERY_CASUAL_ID));
        assertFalse(StyleChips.showsCustomManagement(PromptProfiles.EXCITED_ID));
        assertFalse(StyleChips.showsCustomManagement(null));
    }

    @Test
    public void customOpensOnTheDefaultTemplateWhenNoCustomExists() {
        assertEquals(PromptProfiles.DEFAULT_ID, StyleChips.customEntrySelection(
                PromptProfiles.FORMAL_ID, NO_CUSTOMS));
        assertEquals(PromptProfiles.DEFAULT_ID, StyleChips.customEntrySelection(
                PromptProfiles.CASUAL_ID, NO_CUSTOMS));
        assertEquals(PromptProfiles.DEFAULT_ID, StyleChips.customEntrySelection(
                PromptProfiles.DEFAULT_ID, NO_CUSTOMS));
    }

    @Test
    public void customKeepsOrLandsOnACustomProfileWhenOneExists() {
        assertEquals(CUSTOM_ID, StyleChips.customEntrySelection(CUSTOM_ID, WITH_CUSTOMS));
        assertEquals(CUSTOM_ID, StyleChips.customEntrySelection(
                PromptProfiles.FORMAL_ID, WITH_CUSTOMS));
    }

    @Test
    public void editorEntryHonoursAnExistingRequestedProfile() {
        assertEquals(CUSTOM_ID, StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, CUSTOM_ID, false, WITH_CUSTOMS));
        assertEquals("Work notes", StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, "Work notes", false, WITH_CUSTOMS));
    }

    @Test
    public void editorEntryRequestBeatsTheCustomFold() {
        assertEquals(CUSTOM_ID, StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, CUSTOM_ID, true, WITH_CUSTOMS));
    }

    @Test
    public void editorEntryIgnoresAnUnknownRequest() {
        assertEquals(PromptProfiles.FORMAL_ID, StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, "No such profile", false, WITH_CUSTOMS));
        assertEquals(PromptProfiles.CASUAL_ID, StyleChips.editorEntrySelection(
                PromptProfiles.DEFAULT_ID, "No such profile", false, WITH_CUSTOMS));
    }

    @Test
    public void editorEntryOpenCustomLandsWhereTheChipLands() {
        assertEquals(CUSTOM_ID, StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, null, true, WITH_CUSTOMS));
        assertEquals(PromptProfiles.DEFAULT_ID, StyleChips.editorEntrySelection(
                PromptProfiles.FORMAL_ID, null, true, NO_CUSTOMS));
    }

    @Test
    public void editorEntryWithoutRequestIsTheInitialSelection() {
        assertEquals(PromptProfiles.CASUAL_ID, StyleChips.editorEntrySelection(
                PromptProfiles.DEFAULT_ID, null, false, WITH_CUSTOMS));
        assertEquals(CUSTOM_ID, StyleChips.editorEntrySelection(
                CUSTOM_ID, null, false, WITH_CUSTOMS));
    }

    @Test
    public void firstRunSkipKeepsTheDefaultBase() {
        assertEquals(PromptProfiles.DEFAULT_ID,
                StyleChips.firstRunProfile(PromptProfiles.CASUAL_ID, true));
        assertEquals(PromptProfiles.DEFAULT_ID,
                StyleChips.firstRunProfile(null, true));
    }

    @Test
    public void firstRunUntouchedAppliesThePreselectedCasual() {
        assertEquals(PromptProfiles.CASUAL_ID,
                StyleChips.firstRunProfile(PromptProfiles.CASUAL_ID, false));
        assertEquals(PromptProfiles.CASUAL_ID,
                StyleChips.firstRunProfile(null, false));
    }

    @Test
    public void firstRunAppliesTheChosenPreset() {
        assertEquals(PromptProfiles.FORMAL_ID,
                StyleChips.firstRunProfile(PromptProfiles.FORMAL_ID, false));
        assertEquals(PromptProfiles.VERY_CASUAL_ID,
                StyleChips.firstRunProfile(PromptProfiles.VERY_CASUAL_ID, false));
        assertEquals(PromptProfiles.EXCITED_ID,
                StyleChips.firstRunProfile(PromptProfiles.EXCITED_ID, false));
    }

    @Test
    public void firstRunCustomMeansTheTemplateAsIs() {
        assertEquals(PromptProfiles.DEFAULT_ID,
                StyleChips.firstRunProfile(StyleChips.CUSTOM_TAG, false));
    }
}
