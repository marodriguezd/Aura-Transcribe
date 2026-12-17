package com.marodriguezd.auratranscribe

/**
 * Pure selection arithmetic over a text field's content: which part of
 * the field precedes the caret, what a set-text insertion produces and
 * where the caret lands after it. Kept free of accessibility types so
 * the rules are JVM-testable (AccessibilityInsertionTest reaches them
 * through the accessibility service's static delegates).
 */
object TextFieldSelection {

    @JvmStatic
    fun extract(appPackage: String?, fullText: String?, selStart: Int, selEnd: Int): DictationContext {
        if (fullText == null) return DictationContext.EMPTY
        if (selStart < 0 || selEnd < 0) return DictationContext.of(appPackage, fullText, "")
        val len = fullText.length
        val start = minOf(minOf(selStart, selEnd), len)
        val end = minOf(maxOf(selStart, selEnd), len)
        val before = fullText.substring(0, start)
        val selected = if (end > start) fullText.substring(start, end) else ""
        return DictationContext.of(appPackage, before, selected)
    }

    @JvmStatic
    fun insertAtSelection(existing: String?, selStart: Int, selEnd: Int, insert: String?): String {
        val base = existing ?: ""
        val addition = insert ?: ""
        val start: Int
        val end: Int
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length && selEnd <= base.length) {
            start = minOf(selStart, selEnd)
            end = maxOf(selStart, selEnd)
        } else {
            start = base.length
            end = base.length
        }
        return base.substring(0, start) + addition + base.substring(end)
    }

    @JvmStatic
    fun caretAfterInsert(existing: String?, selStart: Int, selEnd: Int, insertLength: Int): Int {
        val base = existing ?: ""
        val start: Int
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length && selEnd <= base.length) {
            start = minOf(selStart, selEnd)
        } else {
            start = base.length
        }
        return start + maxOf(insertLength, 0)
    }
}
