package dev.notune.transcribe;

import java.util.Objects;

/**
 * Immutable, bounded snapshot of the dictation target context captured before
 * text insertion.
 *
 * <p>Kept pure Java (zero {@code android.*} imports) so it can be unit-tested
 * directly on the JVM. {@link #toString()} intentionally omits user text and
 * reports only lengths so sensitive screen/cursor contents never leak into
 * logs.</p>
 */
public final class DictationContext {

    public static final int MAX_APP_PACKAGE_LENGTH = 128;
    public static final int MAX_TEXT_BEFORE_CURSOR_LENGTH = 400;
    public static final int MAX_SELECTED_TEXT_LENGTH = 500;

    public static final DictationContext EMPTY = new DictationContext("", "", "");

    private final String appPackage;
    private final String textBeforeCursor;
    private final String selectedText;

    public DictationContext(String appPackage, String textBeforeCursor, String selectedText) {
        this.appPackage = normalizeAppPackage(appPackage);
        this.textBeforeCursor = normalizeTextBeforeCursor(textBeforeCursor);
        this.selectedText = normalizeSelectedText(selectedText);
    }

    /**
     * Returns an immutable, normalized {@link DictationContext}, reusing
     * {@link #EMPTY} when all fields are empty after normalization.
     */
    public static DictationContext of(String appPackage, String textBeforeCursor, String selectedText) {
        String pkg = normalizeAppPackage(appPackage);
        String before = normalizeTextBeforeCursor(textBeforeCursor);
        String selected = normalizeSelectedText(selectedText);
        if (pkg.isEmpty() && before.isEmpty() && selected.isEmpty()) {
            return EMPTY;
        }
        return new DictationContext(pkg, before, selected);
    }

    private static String normalizeAppPackage(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.length() > MAX_APP_PACKAGE_LENGTH) {
            return trimmed.substring(0, MAX_APP_PACKAGE_LENGTH);
        }
        return trimmed;
    }

    private static String normalizeTextBeforeCursor(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.length() > MAX_TEXT_BEFORE_CURSOR_LENGTH) {
            return value.substring(value.length() - MAX_TEXT_BEFORE_CURSOR_LENGTH);
        }
        return value;
    }

    private static String normalizeSelectedText(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.length() > MAX_SELECTED_TEXT_LENGTH) {
            return value.substring(0, MAX_SELECTED_TEXT_LENGTH);
        }
        return value;
    }

    public String getAppPackage() {
        return appPackage;
    }

    public String getTextBeforeCursor() {
        return textBeforeCursor;
    }

    public String getSelectedText() {
        return selectedText;
    }

    public boolean isEmpty() {
        return appPackage.isEmpty() && textBeforeCursor.isEmpty() && selectedText.isEmpty();
    }

    /**
     * Combines {@code textBeforeCursor} and {@code selectedText} into a single
     * string for native ephemeral vocabulary extraction. Returns {@code ""}
     * when both text fields are empty.
     */
    public String toEphemeralContextText() {
        if (textBeforeCursor.isEmpty()) {
            return selectedText;
        }
        if (selectedText.isEmpty()) {
            return textBeforeCursor;
        }
        return textBeforeCursor + "\n" + selectedText;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DictationContext)) return false;
        DictationContext that = (DictationContext) o;
        return appPackage.equals(that.appPackage)
                && textBeforeCursor.equals(that.textBeforeCursor)
                && selectedText.equals(that.selectedText);
    }

    @Override
    public int hashCode() {
        return Objects.hash(appPackage, textBeforeCursor, selectedText);
    }

    @Override
    public String toString() {
        return "DictationContext{"
                + "appPackage='" + appPackage + '\''
                + ", textBeforeCursorLen=" + textBeforeCursor.length()
                + ", selectedTextLen=" + selectedText.length()
                + '}';
    }
}
