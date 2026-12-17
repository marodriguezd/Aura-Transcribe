package com.marodriguezd.auratranscribe

import java.util.regex.Pattern

/**
 * Keeps credential-shaped values out of a provider's error message.
 * Covers the key shapes of every provider in the catalogue: bearer
 * tokens, OpenAI-style `sk-…`, OpenRouter `sk-or-…`, Groq
 * `gsk_…`, and any long token a provider echoes back after an
 * `api_key`-style label.
 */
object CredentialRedaction {

    private const val MAX_LENGTH = 180

    @JvmStatic
    fun redact(message: String?): String {
        if (message == null) return ""
        var text = sub(message, "\\s+", " ").trim()
        text = sub(text, "(?i)bearer\\s+\\S+", "Bearer [redacted]")
        text = sub(text, "(?i)(api[_\\s-]?key\\s*[:=]\\s*)\\S{12,}", "$1[redacted]")
        text = sub(text, "(?i)sk-or-[A-Za-z0-9_-]+", "[redacted]")
        text = sub(text, "(?i)gsk_[A-Za-z0-9_-]+", "[redacted]")
        text = sub(text, "(?i)sk-[A-Za-z0-9_-]+", "[redacted]")
        if (text.length > MAX_LENGTH) text = text.substring(0, MAX_LENGTH) + "…"
        return text
    }

    private fun sub(text: String, pattern: String, replacement: String): String =
        Pattern.compile(pattern).matcher(text).replaceAll(replacement)
}
