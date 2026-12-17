package com.marodriguezd.auratranscribe

/**
 * Catalogue of the optional cloud transcription providers (BYOK).
 *
 * Cloud ASR is an opt-in layer only: the on-device engine stays the
 * default and nothing in this class changes behaviour for a user who
 * never selects a cloud engine. Two request shapes cover the catalogue:
 * the OpenAI-compatible `POST /audio/transcriptions` multipart endpoint
 * (OpenAI, Groq and any compatible custom endpoint) and Gemini's
 * `generateContent` with inline audio.
 *
 * Size limits are per request. The file-transcription surface feeds
 * the provider 30-second chunks of 16 kHz mono WAV (~1 MB), far below
 * every limit here; the limits exist so an oversized chunk is refused
 * locally instead of being uploaded and rejected.
 */
object CloudAsrProviders {

    enum class Shape {
        OPENAI_TRANSCRIPTIONS,
        GEMINI_GENERATE_CONTENT,
    }

    class Provider(
        @JvmField val id: String,
        @JvmField val label: String,
        @JvmField val shape: Shape,
        /** Preset base URL; null for the custom provider (user-supplied). */
        @JvmField val baseUrl: String?,
        @JvmField val defaultModel: String,
        /** Maximum audio bytes accepted in a single request. */
        @JvmField val maxAudioBytes: Long,
    )

    private const val OPENAI_MAX_AUDIO_BYTES = 25L * 1024 * 1024

    // Gemini inline requests cap the whole request at ~20 MB and base64
    // inflates the audio by 4/3, so the audio itself stays well under.
    private const val GEMINI_MAX_AUDIO_BYTES = 14L * 1024 * 1024

    const val PROVIDER_OPENAI = "openai"
    const val PROVIDER_GROQ = "groq"
    const val PROVIDER_GEMINI = "gemini"
    const val PROVIDER_CUSTOM = "custom"

    @JvmField
    val PROVIDERS: Array<Provider> = arrayOf(
        Provider(
            PROVIDER_OPENAI, "OpenAI", Shape.OPENAI_TRANSCRIPTIONS,
            "https://api.openai.com/v1", "gpt-4o-transcribe", OPENAI_MAX_AUDIO_BYTES,
        ),
        Provider(
            PROVIDER_GROQ, "Groq", Shape.OPENAI_TRANSCRIPTIONS,
            "https://api.groq.com/openai/v1", "whisper-large-v3-turbo",
            OPENAI_MAX_AUDIO_BYTES,
        ),
        Provider(
            PROVIDER_GEMINI, "Gemini", Shape.GEMINI_GENERATE_CONTENT,
            "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
            GEMINI_MAX_AUDIO_BYTES,
        ),
        Provider(
            PROVIDER_CUSTOM, "Custom", Shape.OPENAI_TRANSCRIPTIONS,
            null, "", OPENAI_MAX_AUDIO_BYTES,
        ),
    )

    @JvmStatic
    fun isProviderAvailable(id: String?): Boolean {
        if (id == null) return false
        for (p in PROVIDERS) if (p.id == id) return true
        return false
    }

    @JvmStatic
    fun providerById(id: String?): Provider {
        for (p in PROVIDERS) if (p.id == id) return p
        return PROVIDERS[PROVIDERS.size - 1]
    }
}
