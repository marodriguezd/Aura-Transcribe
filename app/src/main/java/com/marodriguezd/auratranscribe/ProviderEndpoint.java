package com.marodriguezd.auratranscribe;

/**
 * Turns a configured provider base URL into one concrete endpoint path.
 * Surrounding whitespace and trailing slashes never reach the request builder.
 */
final class ProviderEndpoint {
    private static final String CHAT_COMPLETIONS = "/chat/completions";
    private static final String MODELS = "/models";
    private static final String AUDIO_TRANSCRIPTIONS = "/audio/transcriptions";

    private ProviderEndpoint() {
    }

    static String chatCompletions(String configuredUrl) {
        return resolve(configuredUrl, CHAT_COMPLETIONS);
    }

    static String models(String configuredUrl) {
        return resolve(configuredUrl, MODELS);
    }

    static String audioTranscriptions(String configuredUrl) {
        return resolve(configuredUrl, AUDIO_TRANSCRIPTIONS);
    }

    private static String resolve(String configuredUrl, String path) {
        String base = configuredUrl != null ? configuredUrl.trim() : "";
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base.endsWith(path) ? base : base + path;
    }
}
