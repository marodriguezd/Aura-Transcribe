package dev.notune.transcribe;

/** Keeps credential-shaped values out of a provider's error message. */
final class CredentialRedaction {
    private static final int MAX_LENGTH = 180;

    private CredentialRedaction() {
    }

    static String redact(String message) {
        if (message == null) return "";
        String text = message.replaceAll("\\s+", " ").trim();
        text = text.replaceAll("(?i)bearer\\s+\\S+", "Bearer [redacted]");
        text = text.replaceAll("(?i)sk-[A-Za-z0-9_-]+", "[redacted]");
        if (text.length() > MAX_LENGTH) text = text.substring(0, MAX_LENGTH) + "…";
        return text;
    }
}
