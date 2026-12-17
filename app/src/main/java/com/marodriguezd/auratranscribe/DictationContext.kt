package com.marodriguezd.auratranscribe

import java.util.Objects

class DictationContext(appPackage: String?, textBeforeCursor: String?, selectedText: String?) {

    val appPackage: String = normalizeAppPackage(appPackage)
    val textBeforeCursor: String = normalizeTextBeforeCursor(textBeforeCursor)
    val selectedText: String = normalizeSelectedText(selectedText)

    fun isEmpty(): Boolean =
        appPackage.isEmpty() && textBeforeCursor.isEmpty() && selectedText.isEmpty()

    fun toEphemeralContextText(): String {
        if (textBeforeCursor.isEmpty()) return selectedText
        return if (selectedText.isEmpty()) textBeforeCursor else textBeforeCursor + "\n" + selectedText
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DictationContext) return false
        return appPackage == other.appPackage &&
            textBeforeCursor == other.textBeforeCursor &&
            selectedText == other.selectedText
    }

    override fun hashCode(): Int = Objects.hash(appPackage, textBeforeCursor, selectedText)

    override fun toString(): String =
        "DictationContext{" + "appPackage='" + appPackage + '\'' +
            ", textBeforeCursorLen=" + textBeforeCursor.length +
            ", selectedTextLen=" + selectedText.length + '}'

    companion object {
        const val MAX_APP_PACKAGE_LENGTH = 128
        const val MAX_TEXT_BEFORE_CURSOR_LENGTH = 400
        const val MAX_SELECTED_TEXT_LENGTH = 500

        @JvmField
        val EMPTY = DictationContext("", "", "")

        @JvmStatic
        fun of(appPackage: String?, textBeforeCursor: String?, selectedText: String?): DictationContext {
            val pkg = normalizeAppPackage(appPackage)
            val before = normalizeTextBeforeCursor(textBeforeCursor)
            val selected = normalizeSelectedText(selectedText)
            val empty = pkg.isEmpty() && before.isEmpty() && selected.isEmpty()
            return if (empty) EMPTY else DictationContext(pkg, before, selected)
        }

        private fun normalizeAppPackage(v: String?): String {
            if (v == null) return ""
            val t = v.trim()
            return if (t.length > MAX_APP_PACKAGE_LENGTH) t.substring(0, MAX_APP_PACKAGE_LENGTH) else t
        }

        private fun normalizeTextBeforeCursor(v: String?): String {
            if (v.isNullOrEmpty()) return ""
            return if (v.length > MAX_TEXT_BEFORE_CURSOR_LENGTH) {
                v.substring(v.length - MAX_TEXT_BEFORE_CURSOR_LENGTH)
            } else {
                v
            }
        }

        private fun normalizeSelectedText(v: String?): String {
            if (v.isNullOrEmpty()) return ""
            return if (v.length > MAX_SELECTED_TEXT_LENGTH) {
                v.substring(0, MAX_SELECTED_TEXT_LENGTH)
            } else {
                v
            }
        }
    }
}
