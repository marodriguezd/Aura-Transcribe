package dev.notune.transcribe;

import android.text.InputType;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link InputFieldHeuristic}: the verification pass
 * relies on it to tell a real text field from the invisible input-method stub
 * the launcher keeps around, to keep the pill out of password boxes and to
 * leave digital fields (numbers, phone numbers, dates) alone.
 */
public class InputFieldHeuristicTest {

    private static final boolean TEXT_FIELD = false;
    private static final boolean PASSWORD_FIELD = true;
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;
    private static final int NUMBER = InputType.TYPE_CLASS_NUMBER;
    private static final int PHONE = InputType.TYPE_CLASS_PHONE;
    private static final int DATE = InputType.TYPE_CLASS_DATETIME;

    @Test
    public void testAcceptsALaidOutEditableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, TEXT, 800, 120));
    }

    @Test
    public void testRejectsTheOneByOneInputMethodStub() {
        // The launcher keeps a 1x1 editable view as its input-method client:
        // it holds input focus while no field is on screen.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, TEXT, 1, 1));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, TEXT, 0, 0));
    }

    @Test
    public void testRejectsOurOwnWindows() {
        // The overlay, the voice keyboard and our activities are never targets.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                true, true, true, TEXT_FIELD, TEXT, 800, 120));
    }

    @Test
    public void testRejectsNodesThatAreNotFields() {
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, false, true, TEXT_FIELD, TEXT, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, false, TEXT_FIELD, TEXT, 800, 120));
    }

    @Test
    public void testRejectsPasswordFields() {
        // A password box reports itself as editable and is laid out like any
        // other field: the password flag is the only thing that tells them
        // apart, so the pill has to step aside on it.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, PASSWORD_FIELD, TEXT, 800, 120));
        // The refusal is independent of size and ownership.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, PASSWORD_FIELD, TEXT, 2000, 200));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                true, true, true, PASSWORD_FIELD, TEXT, 1, 1));
    }

    @Test
    public void testAcceptsTheSmallestTouchableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, TEXT,
                InputFieldHeuristic.MIN_VISIBLE_PX,
                InputFieldHeuristic.MIN_VISIBLE_PX));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, TEXT,
                InputFieldHeuristic.MIN_VISIBLE_PX - 1,
                InputFieldHeuristic.MIN_VISIBLE_PX));
    }

    @Test
    public void testRejectsDigitalFields() {
        // A number, a phone number or a date is not a sentence: Wispr Flow's
        // bubble steps aside there, and so does this one.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, NUMBER, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, PHONE, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, DATE, 800, 120));
    }

    @Test
    public void testRejectsDigitalVariationsNotOnlyTheClass() {
        // The class decides, so a decimal or signed number of any variation is
        // still refused; the variation bits are not what makes it digital.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                PHONE | InputType.TYPE_DATETIME_VARIATION_DATE, 800, 120));
    }

    @Test
    public void testAcceptsEveryTextVariation() {
        // Email, URL, search and multi-line fields all take a dictated
        // sentence: only the digital classes are refused.
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 800, 120));
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                TEXT | InputType.TYPE_TEXT_VARIATION_URI, 800, 120));
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 800, 120));
        // A field with no type set (TYPE_NULL) is a text field, not digital.
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, InputType.TYPE_NULL, 800, 120));
    }
}
