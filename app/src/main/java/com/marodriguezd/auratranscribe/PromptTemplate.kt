package com.marodriguezd.auratranscribe

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Selects the prompt that matches the current selection and fills its
 * placeholders. Unknown placeholders are deliberately left untouched.
 */
object PromptTemplate {

    private val PLACEHOLDER: Pattern = Pattern.compile(
        "\\$\\{(output|app_package|text_before|selected_text)\\}",
    )

    @JvmStatic
    fun select(
        resolvedPrompt: String?,
        context: DictationContext?,
        voiceEditEnabled: Boolean,
        voiceEditPrompt: String?,
    ): String? {
        if (context != null && context.selectedText.isNotEmpty()) {
            if (resolvedPrompt != null && resolvedPrompt.contains("\${selected_text}")) {
                return resolvedPrompt
            }
            if (voiceEditEnabled && voiceEditPrompt != null && voiceEditPrompt.trim().isNotEmpty()) {
                return voiceEditPrompt
            }
        }
        return resolvedPrompt
    }

    @JvmStatic
    fun render(template: String?, rawText: String?, context: DictationContext?): String? {
        if (template == null) return null
        val matcher: Matcher = PLACEHOLDER.matcher(template)
        if (!matcher.find()) return template
        val safeContext = context ?: DictationContext.EMPTY
        val safeRawText = rawText ?: ""
        val out = StringBuffer(template.length + safeRawText.length)
        do {
            val key = matcher.group(1)
            val replacement: String = when (key) {
                "output" -> safeRawText
                "app_package" -> safeContext.appPackage
                "text_before" -> safeContext.textBeforeCursor
                "selected_text" -> safeContext.selectedText
                else -> matcher.group(0)
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement))
        } while (matcher.find())
        matcher.appendTail(out)
        return out.toString()
    }
}
