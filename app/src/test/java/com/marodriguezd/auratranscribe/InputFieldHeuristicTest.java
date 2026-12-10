package com.marodriguezd.auratranscribe;

import android.text.InputType;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InputFieldHeuristicTest {

    private static boolean usable(boolean ownPackage, boolean editable, boolean enabled,
                                  boolean password, int inputType, int width, int height) {
        return InputFieldHeuristic.isUsableTextField(
                ownPackage, editable, enabled, password, inputType, width, height);
    }

    private static boolean text(int inputType) {
        return usable(false, true, true, false, inputType, 800, 120);
    }

    @Test
    public void acceptsALaidOutEditableTextField() {
        assertTrue(text(InputType.TYPE_CLASS_TEXT));
    }

    @Test
    public void rejectsTheInvisibleInputMethodStub() {
        assertFalse(usable(false, true, true, false, InputType.TYPE_CLASS_TEXT, 1, 1));
        assertFalse(usable(false, true, true, false, InputType.TYPE_CLASS_TEXT, 0, 0));
    }

    @Test
    public void rejectsOurOwnWindows() {
        assertFalse(usable(true, true, true, false, InputType.TYPE_CLASS_TEXT, 800, 120));
    }

    @Test
    public void rejectsNodesThatAreNotEnabledFields() {
        assertFalse(usable(false, false, true, false, InputType.TYPE_CLASS_TEXT, 800, 120));
        assertFalse(usable(false, true, false, false, InputType.TYPE_CLASS_TEXT, 800, 120));
    }

    @Test
    public void rejectsPasswordFieldsAtAnySizeOrOwnership() {
        assertFalse(usable(false, true, true, true, InputType.TYPE_CLASS_TEXT, 800, 120));
        assertFalse(usable(false, true, true, true, InputType.TYPE_CLASS_TEXT, 2000, 200));
        assertFalse(usable(true, true, true, true, InputType.TYPE_CLASS_TEXT, 1, 1));
    }

    @Test
    public void theMinimumVisibleSizeIsInclusive() {
        assertTrue(usable(false, true, true, false, InputType.TYPE_CLASS_TEXT,
                InputFieldHeuristic.MIN_VISIBLE_PX, InputFieldHeuristic.MIN_VISIBLE_PX));
        assertFalse(usable(false, true, true, false, InputType.TYPE_CLASS_TEXT,
                InputFieldHeuristic.MIN_VISIBLE_PX - 1, InputFieldHeuristic.MIN_VISIBLE_PX));
        assertFalse(usable(false, true, true, false, InputType.TYPE_CLASS_TEXT,
                InputFieldHeuristic.MIN_VISIBLE_PX, InputFieldHeuristic.MIN_VISIBLE_PX - 1));
    }

    @Test
    public void rejectsTheDigitalInputClasses() {
        assertFalse(text(InputType.TYPE_CLASS_NUMBER));
        assertFalse(text(InputType.TYPE_CLASS_PHONE));
        assertFalse(text(InputType.TYPE_CLASS_DATETIME));
    }

    @Test
    public void rejectsDigitalVariationsByClass() {
        assertFalse(text(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL));
        assertFalse(text(InputType.TYPE_CLASS_PHONE | InputType.TYPE_DATETIME_VARIATION_DATE));
    }

    @Test
    public void acceptsEveryTextVariationAndTheUntypedField() {
        assertTrue(text(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS));
        assertTrue(text(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI));
        assertTrue(text(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        assertTrue(text(InputType.TYPE_NULL));
    }
}
