package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DictationContextTest {

    private static String repeated(int count, char from) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append((char) (from + (i % 26)));
        return sb.toString();
    }

    @Test
    public void nullAndBlankInputsNormalizeToTheEmptyContext() {
        DictationContext context = new DictationContext(null, null, null);
        assertEquals("", context.getAppPackage());
        assertEquals("", context.getTextBeforeCursor());
        assertEquals("", context.getSelectedText());
        assertTrue(context.isEmpty());
        assertEquals(DictationContext.EMPTY, context);
        assertSame(DictationContext.EMPTY, DictationContext.of(null, null, null));
        assertSame(DictationContext.EMPTY, DictationContext.of("   \t\n  ", "", ""));
    }

    @Test
    public void theAppPackageIsTrimmedAndCapped() {
        assertEquals("com.example.chat",
                DictationContext.of("  com.example.chat  ", "", "").getAppPackage());
        assertFalse(DictationContext.of("com.example.chat", "", "").isEmpty());

        String longPackage = repeated(160, 'a');
        String capped = DictationContext.of("  " + longPackage + "  ", "", "").getAppPackage();
        assertEquals(DictationContext.MAX_APP_PACKAGE_LENGTH, capped.length());
        assertEquals(longPackage.substring(0, 128), capped);
    }

    @Test
    public void theCursorTextKeepsItsTail() {
        String input = repeated(650, '0');
        DictationContext context = DictationContext.of("com.example.notes", input, "");
        assertEquals(DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH,
                context.getTextBeforeCursor().length());
        assertEquals(input.substring(input.length() - 400), context.getTextBeforeCursor());
    }

    @Test
    public void theSelectedTextKeepsItsHead() {
        String input = repeated(750, 'a');
        DictationContext context = DictationContext.of("com.example.notes", "", input);
        assertEquals(DictationContext.MAX_SELECTED_TEXT_LENGTH, context.getSelectedText().length());
        assertEquals(input.substring(0, 500), context.getSelectedText());
    }

    @Test
    public void toStringNeverExposesUserText() {
        String before = "CONFIDENTIAL_BEFORE_CURSOR_12345";
        String selected = "SECRET_SELECTED_TEXT_67890";
        String rendered = DictationContext.of("com.example.mail", before, selected).toString();
        assertTrue(rendered.contains("com.example.mail"));
        assertTrue(rendered.contains("textBeforeCursorLen=" + before.length()));
        assertTrue(rendered.contains("selectedTextLen=" + selected.length()));
        assertFalse(rendered.contains(before));
        assertFalse(rendered.contains(selected));
    }

    @Test
    public void theEphemeralContextJoinsTheNonEmptyFields() {
        assertEquals("", DictationContext.EMPTY.toEphemeralContextText());
        assertEquals("", DictationContext.of("com.example.app", "", "").toEphemeralContextText());
        assertEquals("before text",
                DictationContext.of("com.example.app", "before text", "").toEphemeralContextText());
        assertEquals("selected text",
                DictationContext.of("com.example.app", "", "selected text").toEphemeralContextText());
        assertEquals("before text\nselected text",
                DictationContext.of("com.example.app", "before text", "selected text")
                        .toEphemeralContextText());
    }

    @Test
    public void equalityCoversAllThreeFields() {
        DictationContext a = DictationContext.of("pkg", "before", "sel");
        assertEquals(a, DictationContext.of("pkg", "before", "sel"));
        assertEquals(a.hashCode(), DictationContext.of("pkg", "before", "sel").hashCode());
        assertFalse(a.equals(DictationContext.of("pkg", "before", "other")));
        assertFalse(a.equals(DictationContext.of("pkg", "other", "sel")));
        assertFalse(a.equals(DictationContext.of("other", "before", "sel")));
        assertFalse(a.equals(null));
    }
}
