package com.marodriguezd.auratranscribe;

/**
 * Catalogue of the optional cloud transcription providers (BYOK).
 *
 * <p>Cloud ASR is an opt-in layer only: the on-device engine stays the
 * default and nothing in this class changes behaviour for a user who
 * never selects a cloud engine. Two request shapes cover the catalogue:
 * the OpenAI-compatible {@code POST /audio/transcriptions} multipart
 * endpoint (OpenAI, Groq and any compatible custom endpoint) and
 * Gemini's {@code generateContent} with inline audio.
 *
 * <p>Size limits are per request. The file-transcription surface feeds
 * the provider 30-second chunks of 16 kHz mono WAV (~1 MB), far below
 * every limit here; the limits exist so an oversized chunk is refused
 * locally instead of being uploaded and rejected.
 */
final class CloudAsrProviders {
    private CloudAsrProviders() {
    }

    enum Shape {
        OPENAI_TRANSCRIPTIONS,
        GEMINI_GENERATE_CONTENT
    }

    static final class Provider {
        public final String id;
        public final String label;
        public final Shape shape;
        /** Preset base URL; null for the custom provider (user-supplied). */
        public final String baseUrl;
        public final String defaultModel;
        /** Maximum audio bytes accepted in a single request. */
        public final long maxAudioBytes;

        Provider(String id, String label, Shape shape, String baseUrl,
                 String defaultModel, long maxAudioBytes) {
            this.id = id;
            this.label = label;
            this.shape = shape;
            this.baseUrl = baseUrl;
            this.defaultModel = defaultModel;
            this.maxAudioBytes = maxAudioBytes;
        }
    }

    private static final long OPENAI_MAX_AUDIO_BYTES = 25L * 1024 * 1024;
    // Gemini inline requests cap the whole request at ~20 MB and base64
    // inflates the audio by 4/3, so the audio itself stays well under.
    private static final long GEMINI_MAX_AUDIO_BYTES = 14L * 1024 * 1024;

    static final String PROVIDER_OPENAI = "openai";
    static final String PROVIDER_GROQ = "groq";
    static final String PROVIDER_GEMINI = "gemini";
    static final String PROVIDER_CUSTOM = "custom";

    static final Provider[] PROVIDERS = new Provider[] {
        new Provider(PROVIDER_OPENAI, "OpenAI", Shape.OPENAI_TRANSCRIPTIONS,
                "https://api.openai.com/v1", "gpt-4o-transcribe", OPENAI_MAX_AUDIO_BYTES),
        new Provider(PROVIDER_GROQ, "Groq", Shape.OPENAI_TRANSCRIPTIONS,
                "https://api.groq.com/openai/v1", "whisper-large-v3-turbo",
                OPENAI_MAX_AUDIO_BYTES),
        new Provider(PROVIDER_GEMINI, "Gemini", Shape.GEMINI_GENERATE_CONTENT,
                "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
                GEMINI_MAX_AUDIO_BYTES),
        new Provider(PROVIDER_CUSTOM, "Custom", Shape.OPENAI_TRANSCRIPTIONS,
                null, "", OPENAI_MAX_AUDIO_BYTES),
    };

    static boolean isProviderAvailable(String id) {
        if (id == null) return false;
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return true;
        return false;
    }

    static Provider providerById(String id) {
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return p;
        return PROVIDERS[PROVIDERS.length - 1];
    }
}
