package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link InputFieldHeuristic}: the verification pass
 * relies on it to tell a real text field from the invisible input-method stub
 * the launcher keeps around, and to keep the pill out of password boxes.
 */
public class InputFieldHeuristicTest {

    private static final boolean TEXT_FIELD = false;
    private static final boolean PASSWORD_FIELD = true;

    @Test
    public void testAcceptsALaidOutEditableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, 800, 120));
    }

    @Test
    public void testRejectsTheOneByOneInputMethodStub() {
        // The launcher keeps a 1x1 editable view as its input-method client:
        // it holds input focus while no field is on screen.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, 1, 1));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD, 0, 0));
    }

    @Test
    public void testRejectsOurOwnWindows() {
        // The overlay, the voice keyboard and our activities are never targets.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                true, true, true, TEXT_FIELD, 800, 120));
    }

    @Test
    public void testRejectsNodesThatAreNotFields() {
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, false, true, TEXT_FIELD, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, false, TEXT_FIELD, 800, 120));
    }

    @Test
    public void testRejectsPasswordFields() {
        // A password box reports itself as editable and is laid out like any
        // other field: the password flag is the only thing that tells them
        // apart, so the pill has to step aside on it.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, PASSWORD_FIELD, 800, 120));
        // The refusal is independent of size and ownership.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, PASSWORD_FIELD, 2000, 200));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                true, true, true, PASSWORD_FIELD, 1, 1));
    }

    @Test
    public void testAcceptsTheSmallestTouchableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                InputFieldHeuristic.MIN_VISIBLE_PX,
                InputFieldHeuristic.MIN_VISIBLE_PX));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, TEXT_FIELD,
                InputFieldHeuristic.MIN_VISIBLE_PX - 1,
                InputFieldHeuristic.MIN_VISIBLE_PX));
    }
}
