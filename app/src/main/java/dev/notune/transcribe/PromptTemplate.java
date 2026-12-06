package dev.notune.transcribe;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Selects the prompt that matches the current selection and fills its
 * placeholders. Unknown placeholders are deliberately left untouched.
 */
final class PromptTemplate {
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\$\\{(output|app_package|text_before|selected_text)\\}");

    private PromptTemplate() {
    }

    static String select(String resolvedPrompt, DictationContext context,
                         boolean voiceEditEnabled, String voiceEditPrompt) {
        if (context != null && !context.getSelectedText().isEmpty()) {
            if (resolvedPrompt != null && resolvedPrompt.contains("${selected_text}")) {
                return resolvedPrompt;
            }
            if (voiceEditEnabled && voiceEditPrompt != null && !voiceEditPrompt.trim().isEmpty()) {
                return voiceEditPrompt;
            }
        }
        return resolvedPrompt;
    }

    static String render(String template, String rawText, DictationContext context) {
        if (template == null) return null;
        Matcher matcher = PLACEHOLDER.matcher(template);
        if (!matcher.find()) {
            return template;
        }
        DictationContext safeContext = context != null ? context : DictationContext.EMPTY;
        String safeRawText = rawText != null ? rawText : "";
        StringBuffer out = new StringBuffer(template.length() + safeRawText.length());
        do {
            String key = matcher.group(1);
            String replacement;
            if ("output".equals(key)) {
                replacement = safeRawText;
            } else if ("app_package".equals(key)) {
                replacement = safeContext.getAppPackage();
            } else if ("text_before".equals(key)) {
                replacement = safeContext.getTextBeforeCursor();
            } else if ("selected_text".equals(key)) {
                replacement = safeContext.getSelectedText();
            } else {
                replacement = matcher.group(0);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        } while (matcher.find());
        matcher.appendTail(out);
        return out.toString();
    }
}
