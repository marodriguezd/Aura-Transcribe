package com.marodriguezd.auratranscribe

/**
 * Registry of every marker/config file name the app keeps in
 * `filesDir()`. These names are a frozen on-disk contract: the Rust
 * engine reads several of them directly, so a name must never be renamed
 * or reformatted — this class only gives each one a single home so a typo
 * at a call site cannot silently create a marker nobody reads.
 *
 * Ownership notes: [PP_LOCAL_MODEL] is written by
 * `LocalLlmModelStore` with its own atomic writer, and the
 * `pp_api_key*` files belong to `SecureCredentialStore` /
 * `CredentialMigration`; they are registered here so the registry
 * is complete, not because `MarkerFileHelper` manages them.
 */
object MarkerStore {
    const val PP_ENABLED = "pp_enabled"
    const val PP_PROVIDER = "pp_provider"
    const val PP_API_URL = "pp_api_url"
    const val PP_MODEL = "pp_model"
    const val PP_PROMPT = "pp_prompt"
    const val PP_PROMPT_PROFILE = "pp_prompt_profile"
    const val PP_VOICE_EDIT = "pp_voice_edit"
    const val PP_LOCAL_THREADS = "pp_local_threads"
    const val PP_LOCAL_CTX = "pp_local_ctx"

    // User's idle-unload window for the local refinement model
    // (DeviceMemoryPolicy.IdleUnloadPreference); absent = per-tier policy.
    const val PP_LOCAL_IDLE_UNLOAD = "pp_local_idle_unload"

    // Bench-only M5 backend switch for the LiteRT-LM engine
    // (Residency front): "gpu" asks the next .litertlm load for the
    // GPU backend; absent or anything else keeps the shipped CPU
    // preference. Written by the bench spinner in
    // PostProcessSettingsActivity; read by LiteRtLlmBridge.
    const val LITERT_BACKEND = "litert_backend"
    const val MIC_MODE = "mic_mode"
    const val AUTO_LEARN_WORDS = "auto_learn_words"
    const val FLOATING_FIELD_SCOPE = "floating_text_field_scope"
    const val MIGRATION_SENTINEL = "pp_migrated"

    // Engine markers (AGENTS.md §4.3), also read directly by Rust.
    const val AUTO_RECORD = "auto_record"
    const val SELECT_TRANSCRIPTION = "select_transcription"
    const val PAUSE_AUDIO = "pause_audio"
    const val STOP_ON_HIDE = "stop_on_hide"
    const val AUTO_STOP = "auto_stop"
    const val DICTATION_CLEANUP = "dictation_cleanup"
    const val MODEL_LANGUAGE = "model_language"
    const val DEVICE_LANGUAGE = "device_language"
    const val MODEL_TRANSLATE = "model_translate"
    const val ACTIVE_MODEL = "active_model"
    const val MODEL_THREADS = "model_threads"
    const val STREAM_CONTEXT_RIGHT = "stream_context_right"
    const val HARDWARE_BACKEND = "hardware_backend"
    const val CUSTOM_WORDS = "custom_words"
    const val CUSTOM_WORDS_CANDIDATES = "custom_words_candidates"

    // Sidecar of custom_words: the entries the correction learner put
    // there (one per line, same text as the dictionary line). Java-only;
    // the Rust corrector never reads it, so the dictionary format the
    // corrector parses stays exactly as it was.
    const val CUSTOM_WORDS_ORIGINS = "custom_words_origins"

    // The dictionary's second source: the terms list (one correct
    // spelling per line, no wrong side), edited by hand on the
    // Dictionary screen. The Rust corrector reads it directly and
    // merges it over custom_words; the proximity stage (§8.3) matches
    // the terms through the same matcher as the pairs.
    const val DICTIONARY_TERMS = "dictionary_terms"

    // Post-processing files owned by other stores (see class javadoc).
    const val PP_LOCAL_MODEL = "pp_local_model"
    const val PP_STYLE_CONTEXTS = "pp_style_contexts"
    const val PP_ACTIVE_STYLE_CONTEXT = "pp_active_style_context"
    const val PP_APP_PROFILES = "pp_app_profiles"
    const val PP_API_KEY_ENC = "pp_api_key_enc"
    const val PP_API_KEY_LEGACY = "pp_api_key"
    const val PP_API_KEY_MIGRATED = "pp_api_key_migrated"

    // Optional cloud ASR (BYOK): engine choice, provider, endpoint and
    // model are plain markers; the API key file belongs to
    // SecureCredentialStore under its own name (see PP_API_KEY_ENC note).
    const val CLOUD_ASR_ENGINE = "cloud_asr_engine"
    const val CLOUD_ASR_PROVIDER = "cloud_asr_provider"
    const val CLOUD_ASR_API_URL = "cloud_asr_api_url"
    const val CLOUD_ASR_MODEL = "cloud_asr_model"
    const val CLOUD_ASR_API_KEY_ENC = "cloud_asr_api_key_enc"

    // Subtitle, overlay, appearance and history files.
    const val SUBTITLE_TRANSLATION_TARGET = "subtitle_translation_target"
    const val SUBTITLE_SOURCE_LANGUAGE = "subtitle_source_language"
    const val SUBTITLE_LINES = "subtitle_lines"
    const val SUBTITLE_OVERLAY_Y = "subtitle_overlay_y"
    const val FLOATING_BUBBLE_POS = "floating_bubble_pos"
    const val FLOATING_SNOOZED = "floating_snoozed"
    const val FLOATING_BUBBLE_MODE = "floating_bubble_mode"
    const val FLOATING_TUTORIAL_SEEN = "floating_tutorial_seen"
    const val THEME_MODE = "theme_mode"
    const val APP_UI_LANGUAGE = "app_ui_language"
    const val DICTATION_HISTORY = "dictation_history"
    const val NOTES = "notes"
    const val SNIPPETS = "snippets"

    @JvmField
    val ALL: Array<String> = arrayOf(
        PP_ENABLED,
        PP_PROVIDER,
        PP_API_URL,
        PP_MODEL,
        PP_PROMPT,
        PP_PROMPT_PROFILE,
        PP_VOICE_EDIT,
        PP_LOCAL_THREADS,
        PP_LOCAL_CTX,
        MIC_MODE,
        AUTO_LEARN_WORDS,
        FLOATING_FIELD_SCOPE,
        MIGRATION_SENTINEL,
        AUTO_RECORD,
        SELECT_TRANSCRIPTION,
        PAUSE_AUDIO,
        STOP_ON_HIDE,
        AUTO_STOP,
        DICTATION_CLEANUP,
        MODEL_LANGUAGE,
        DEVICE_LANGUAGE,
        MODEL_TRANSLATE,
        ACTIVE_MODEL,
        MODEL_THREADS,
        STREAM_CONTEXT_RIGHT,
        HARDWARE_BACKEND,
        CUSTOM_WORDS,
        CUSTOM_WORDS_CANDIDATES,
        CUSTOM_WORDS_ORIGINS,
        PP_LOCAL_MODEL,
        PP_STYLE_CONTEXTS,
        PP_ACTIVE_STYLE_CONTEXT,
        PP_APP_PROFILES,
        PP_API_KEY_ENC,
        PP_API_KEY_LEGACY,
        PP_API_KEY_MIGRATED,
        SUBTITLE_TRANSLATION_TARGET,
        SUBTITLE_SOURCE_LANGUAGE,
        SUBTITLE_LINES,
        SUBTITLE_OVERLAY_Y,
        FLOATING_BUBBLE_POS,
        FLOATING_SNOOZED,
        FLOATING_BUBBLE_MODE,
        FLOATING_TUTORIAL_SEEN,
        THEME_MODE,
        APP_UI_LANGUAGE,
        DICTATION_HISTORY,
        NOTES,
        SNIPPETS,
        CLOUD_ASR_ENGINE,
        CLOUD_ASR_PROVIDER,
        CLOUD_ASR_API_URL,
        CLOUD_ASR_MODEL,
        CLOUD_ASR_API_KEY_ENC,
        DICTIONARY_TERMS,
        PP_LOCAL_IDLE_UNLOAD,
        LITERT_BACKEND
    )

    @JvmStatic
    fun isKnown(name: String?): Boolean {
        if (name == null) return false
        for (known in ALL) if (known == name) return true
        return false
    }
}
