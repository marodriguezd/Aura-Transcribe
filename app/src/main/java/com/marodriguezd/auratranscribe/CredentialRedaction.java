package com.marodriguezd.auratranscribe;

/**
 * Keeps credential-shaped values out of a provider's error message.
 * Covers the key shapes of every provider in the catalogue: bearer
 * tokens, OpenAI-style {@code sk-…}, OpenRouter {@code sk-or-…}, Groq
 * {@code gsk_…}, and any long token a provider echoes back after an
 * {@code api_key}-style label.
 */
final class CredentialRedaction {
    private static final int MAX_LENGTH = 180;

    private CredentialRedaction() {
    }

    static String redact(String message) {
        if (message == null) return "";
        String text = message.replaceAll("\\s+", " ").trim();
        text = text.replaceAll("(?i)bearer\\s+\\S+", "Bearer [redacted]");
        text = text.replaceAll("(?i)(api[_\\s-]?key\\s*[:=]\\s*)\\S{12,}", "$1[redacted]");
        text = text.replaceAll("(?i)sk-or-[A-Za-z0-9_-]+", "[redacted]");
        text = text.replaceAll("(?i)gsk_[A-Za-z0-9_-]+", "[redacted]");
        text = text.replaceAll("(?i)sk-[A-Za-z0-9_-]+", "[redacted]");
        if (text.length() > MAX_LENGTH) text = text.substring(0, MAX_LENGTH) + "…";
        return text;
    }
}
