package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM unit tests for {@link DictationContext} normalization, bounds,
 * and log redaction, plus pure selection slicing in
 * {@link FloatingDictationAccessibilityService#extractContextFromText}.
 */
public class DictationContextTest {

    @Test
    public void nullAndBlankInputsNormalizeToEmpty() {
        DictationContext ctx = new DictationContext(null, null, null);
        assertEquals("", ctx.getAppPackage());
        assertEquals("", ctx.getTextBeforeCursor());
        assertEquals("", ctx.getSelectedText());
        assertTrue(ctx.isEmpty());
        assertEquals(DictationContext.EMPTY, ctx);

        assertSame(DictationContext.EMPTY, DictationContext.of(null, null, null));
        assertSame(DictationContext.EMPTY, DictationContext.of("   \t\n  ", "", ""));
    }

    @Test
    public void appPackageIsTrimmedAndCappedAt128Chars() {
        DictationContext trimmed = DictationContext.of("  com.example.chat  ", "", "");
        assertEquals("com.example.chat", trimmed.getAppPackage());
        assertFalse(trimmed.isEmpty());

        StringBuilder longPkg = new StringBuilder();
        for (int i = 0; i < 160; i++) {
            longPkg.append((char) ('a' + (i % 26)));
        }
        DictationContext capped = DictationContext.of("  " + longPkg + "  ", "", "");
        assertEquals(DictationContext.MAX_APP_PACKAGE_LENGTH, capped.getAppPackage().length());
        assertEquals(longPkg.substring(0, 128), capped.getAppPackage());
    }

    @Test
    public void textBeforeCursorKeepsLast400Chars() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 650; i++) {
            sb.append((char) ('0' + (i % 10)));
        }
        String input = sb.toString();

        DictationContext ctx = DictationContext.of("com.example.notes", input, "");
        assertEquals(DictationContext.MAX_TEXT_BEFORE_CURSOR_LENGTH,
                ctx.getTextBeforeCursor().length());
        assertEquals(input.substring(input.length() - 400), ctx.getTextBeforeCursor());
    }

    @Test
    public void selectedTextKeepsFirst500Chars() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 750; i++) {
            sb.append((char) ('a' + (i % 26)));
        }
        String input = sb.toString();

        DictationContext ctx = DictationContext.of("com.example.notes", "", input);
        assertEquals(DictationContext.MAX_SELECTED_TEXT_LENGTH,
                ctx.getSelectedText().length());
        assertEquals(input.substring(0, 500), ctx.getSelectedText());
    }

    @Test
    public void toStringNeverExposesUserText() {
        String secretBefore = "CONFIDENTIAL_BEFORE_CURSOR_12345";
        String secretSelected = "SECRET_SELECTED_TEXT_67890";
        DictationContext ctx = DictationContext.of(
                "com.example.mail", secretBefore, secretSelected);

        String rendered = ctx.toString();
        assertTrue(rendered.contains("com.example.mail"));
        assertTrue(rendered.contains("textBeforeCursorLen=" + secretBefore.length()));
        assertTrue(rendered.contains("selectedTextLen=" + secretSelected.length()));
        assertFalse("textBeforeCursor must never appear in toString()",
                rendered.contains(secretBefore));
        assertFalse("selectedText must never appear in toString()",
                rendered.contains(secretSelected));
    }

    @Test
    public void accessibilityTextExtractionHandlesCursorSelectionAndUnknownBounds() {
        DictationContext withSelection = FloatingDictationAccessibilityService
                .extractContextFromText("com.example.editor", "Hello brave world", 6, 11);
        assertEquals("com.example.editor", withSelection.getAppPackage());
        assertEquals("Hello ", withSelection.getTextBeforeCursor());
        assertEquals("brave", withSelection.getSelectedText());

        DictationContext reversedSelection = FloatingDictationAccessibilityService
                .extractContextFromText("com.example.editor", "Hello brave world", 11, 6);
        assertEquals("Hello ", reversedSelection.getTextBeforeCursor());
        assertEquals("brave", reversedSelection.getSelectedText());

        DictationContext caretOnly = FloatingDictationAccessibilityService
                .extractContextFromText("com.example.editor", "Hello world", 5, 5);
        assertEquals("Hello", caretOnly.getTextBeforeCursor());
        assertEquals("", caretOnly.getSelectedText());

        DictationContext unknownBounds = FloatingDictationAccessibilityService
                .extractContextFromText("com.example.editor", "Hello world", -1, -1);
        assertEquals("Hello world", unknownBounds.getTextBeforeCursor());
        assertEquals("", unknownBounds.getSelectedText());

        assertEquals(DictationContext.EMPTY,
                FloatingDictationAccessibilityService.captureActiveContextSnapshot());
    }

    @Test
    public void toEphemeralContextTextCombinesNonEmptyFields() {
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
}
