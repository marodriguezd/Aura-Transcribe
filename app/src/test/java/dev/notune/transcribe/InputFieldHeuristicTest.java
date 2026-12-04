package dev.notune.transcribe;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link InputFieldHeuristic}: the verification pass
 * relies on it to tell a real text field from the invisible input-method stub
 * the launcher keeps around.
 */
public class InputFieldHeuristicTest {

    @Test
    public void testAcceptsALaidOutEditableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true, 800, 120));
    }

    @Test
    public void testRejectsTheOneByOneInputMethodStub() {
        // The launcher keeps a 1x1 editable view as its input-method client:
        // it holds input focus while no field is on screen.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, 1, 1));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true, 0, 0));
    }

    @Test
    public void testRejectsOurOwnWindows() {
        // The overlay, the voice keyboard and our activities are never targets.
        assertFalse(InputFieldHeuristic.isUsableTextField(
                true, true, true, 800, 120));
    }

    @Test
    public void testRejectsNodesThatAreNotFields() {
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, false, true, 800, 120));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, false, 800, 120));
    }

    @Test
    public void testAcceptsTheSmallestTouchableField() {
        assertTrue(InputFieldHeuristic.isUsableTextField(
                false, true, true,
                InputFieldHeuristic.MIN_VISIBLE_PX,
                InputFieldHeuristic.MIN_VISIBLE_PX));
        assertFalse(InputFieldHeuristic.isUsableTextField(
                false, true, true,
                InputFieldHeuristic.MIN_VISIBLE_PX - 1,
                InputFieldHeuristic.MIN_VISIBLE_PX));
    }
}
