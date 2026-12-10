package com.marodriguezd.auratranscribe;

import java.util.Objects;

public final class DictationContext {
    public static final int MAX_APP_PACKAGE_LENGTH = 128;
    public static final int MAX_TEXT_BEFORE_CURSOR_LENGTH = 400;
    public static final int MAX_SELECTED_TEXT_LENGTH = 500;
    public static final DictationContext EMPTY = new DictationContext("", "", "");
    private final String appPackage, textBeforeCursor, selectedText;

    public DictationContext(String appPackage, String textBeforeCursor, String selectedText) {
        this.appPackage = normalizeAppPackage(appPackage);
        this.textBeforeCursor = normalizeTextBeforeCursor(textBeforeCursor);
        this.selectedText = normalizeSelectedText(selectedText);
    }

    public static DictationContext of(String appPackage, String textBeforeCursor, String selectedText) {
        String pkg = normalizeAppPackage(appPackage);
        String before = normalizeTextBeforeCursor(textBeforeCursor);
        String selected = normalizeSelectedText(selectedText);
        boolean empty = pkg.isEmpty() && before.isEmpty() && selected.isEmpty();
        return empty ? EMPTY : new DictationContext(pkg, before, selected);
    }

    private static String normalizeAppPackage(String v) {
        if (v == null) return "";
        String t = v.trim();
        return t.length() > MAX_APP_PACKAGE_LENGTH ? t.substring(0, MAX_APP_PACKAGE_LENGTH) : t;
    }

    private static String normalizeTextBeforeCursor(String v) {
        if (v == null || v.isEmpty()) return "";
        return v.length() > MAX_TEXT_BEFORE_CURSOR_LENGTH ? v.substring(v.length() - MAX_TEXT_BEFORE_CURSOR_LENGTH) : v;
    }

    private static String normalizeSelectedText(String v) {
        if (v == null || v.isEmpty()) return "";
        return v.length() > MAX_SELECTED_TEXT_LENGTH ? v.substring(0, MAX_SELECTED_TEXT_LENGTH) : v;
    }

    public String getAppPackage() { return appPackage; }
    public String getTextBeforeCursor() { return textBeforeCursor; }
    public String getSelectedText() { return selectedText; }
    public boolean isEmpty() { return appPackage.isEmpty() && textBeforeCursor.isEmpty() && selectedText.isEmpty(); }
    public String toEphemeralContextText() {
        if (textBeforeCursor.isEmpty()) return selectedText;
        return selectedText.isEmpty() ? textBeforeCursor : textBeforeCursor + "\n" + selectedText;
    }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DictationContext)) return false;
        DictationContext t = (DictationContext) o;
        return appPackage.equals(t.appPackage)
                && textBeforeCursor.equals(t.textBeforeCursor)
                && selectedText.equals(t.selectedText);
    }

    @Override public int hashCode() { return Objects.hash(appPackage, textBeforeCursor, selectedText); }
    @Override public String toString() {
        return "DictationContext{" + "appPackage='" + appPackage + '\''
                + ", textBeforeCursorLen=" + textBeforeCursor.length()
                + ", selectedTextLen=" + selectedText.length() + '}';
    }
}
