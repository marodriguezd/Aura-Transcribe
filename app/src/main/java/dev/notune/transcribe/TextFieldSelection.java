package dev.notune.transcribe;

final class TextFieldSelection {
    private TextFieldSelection() {
    }

    static DictationContext extract(String appPackage, String fullText, int selStart, int selEnd) {
        if (fullText == null) return DictationContext.EMPTY;
        if (selStart < 0 || selEnd < 0) {
            return DictationContext.of(appPackage, fullText, "");
        }
        int len = fullText.length();
        int start = Math.min(Math.min(selStart, selEnd), len);
        int end = Math.min(Math.max(selStart, selEnd), len);
        String before = fullText.substring(0, start);
        String selected = end > start ? fullText.substring(start, end) : "";
        return DictationContext.of(appPackage, before, selected);
    }

    static String insertAtSelection(String existing, int selStart, int selEnd, String insert) {
        String base = existing == null ? "" : existing;
        String addition = insert == null ? "" : insert;
        int start;
        int end;
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length() && selEnd <= base.length()) {
            start = Math.min(selStart, selEnd);
            end = Math.max(selStart, selEnd);
        } else {
            start = base.length();
            end = base.length();
        }
        return base.substring(0, start) + addition + base.substring(end);
    }

    static int caretAfterInsert(String existing, int selStart, int selEnd, int insertLength) {
        String base = existing == null ? "" : existing;
        int start;
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length() && selEnd <= base.length()) {
            start = Math.min(selStart, selEnd);
        } else {
            start = base.length();
        }
        return start + Math.max(insertLength, 0);
    }
}
