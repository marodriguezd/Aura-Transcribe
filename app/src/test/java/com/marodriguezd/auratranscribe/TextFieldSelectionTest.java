package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TextFieldSelectionTest {

    private static DictationContext extract(String text, int start, int end) {
        return TextFieldSelection.extract("com.example.editor", text, start, end);
    }

    @Test
    public void aForwardSelectionSplitsTextBeforeAndSelected() {
        DictationContext context = extract("Hello brave world", 6, 11);
        assertEquals("com.example.editor", context.getAppPackage());
        assertEquals("Hello ", context.getTextBeforeCursor());
        assertEquals("brave", context.getSelectedText());
    }

    @Test
    public void aReversedSelectionIsNormalized() {
        DictationContext context = extract("Hello brave world", 11, 6);
        assertEquals("Hello ", context.getTextBeforeCursor());
        assertEquals("brave", context.getSelectedText());
    }

    @Test
    public void aCaretWithoutSelectionHasNoSelectedText() {
        DictationContext context = extract("Hello world", 5, 5);
        assertEquals("Hello", context.getTextBeforeCursor());
        assertEquals("", context.getSelectedText());
    }

    @Test
    public void unknownBoundsFallBackToTheWholeTextBeforeTheCursor() {
        DictationContext context = extract("Hello world", -1, -1);
        assertEquals("Hello world", context.getTextBeforeCursor());
        assertEquals("", context.getSelectedText());
    }

    @Test
    public void outOfRangeBoundsAreClampedInsteadOfThrowing() {
        DictationContext context = extract("Hello", 3, 99);
        assertEquals("Hel", context.getTextBeforeCursor());
        assertEquals("lo", context.getSelectedText());
        assertEquals("", extract("Hello", 99, 120).getSelectedText());
        assertEquals("Hello", extract("Hello", -5, 99).getTextBeforeCursor());
    }

    @Test
    public void aNullTextBecomesTheEmptyContext() {
        assertEquals(DictationContext.EMPTY, TextFieldSelection.extract("pkg", null, 0, 0));
    }
}
