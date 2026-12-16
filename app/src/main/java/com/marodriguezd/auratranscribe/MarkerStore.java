package com.marodriguezd.auratranscribe;

/**
 * Registry of every marker/config file name the app keeps in
 * {@code filesDir()}. These names are a frozen on-disk contract: the Rust
 * engine reads several of them directly, so a name must never be renamed
 * or reformatted — this class only gives each one a single home so a typo
 * at a call site cannot silently create a marker nobody reads.
 *
 * <p>Ownership notes: {@link #PP_LOCAL_MODEL} is written by
 * {@code LocalLlmModelStore} with its own atomic writer, and the
 * {@code pp_api_key*} files belong to {@code SecureCredentialStore} /
 * {@code CredentialMigration}; they are registered here so the registry
 * is complete, not because {@code MarkerFileHelper} manages them.
 */
final class MarkerStore {
    static final String PP_ENABLED = "pp_enabled";
    static final String PP_PROVIDER = "pp_provider";
    static final String PP_API_URL = "pp_api_url";
    static final String PP_MODEL = "pp_model";
    static final String PP_PROMPT = "pp_prompt";
    static final String PP_PROMPT_PROFILE = "pp_prompt_profile";
    static final String PP_VOICE_EDIT = "pp_voice_edit";
    static final String PP_LOCAL_THREADS = "pp_local_threads";
    static final String PP_LOCAL_CTX = "pp_local_ctx";
    // User's idle-unload window for the local refinement model
    // (DeviceMemoryPolicy.IdleUnloadPreference); absent = per-tier policy.
    static final String PP_LOCAL_IDLE_UNLOAD = "pp_local_idle_unload";
    static final String MIC_MODE = "mic_mode";
    static final String AUTO_LEARN_WORDS = "auto_learn_words";
    static final String FLOATING_FIELD_SCOPE = "floating_text_field_scope";
    static final String MIGRATION_SENTINEL = "pp_migrated";

    // Engine markers (AGENTS.md §4.3), also read directly by Rust.
    static final String AUTO_RECORD = "auto_record";
    static final String SELECT_TRANSCRIPTION = "select_transcription";
    static final String PAUSE_AUDIO = "pause_audio";
    static final String STOP_ON_HIDE = "stop_on_hide";
    static final String AUTO_STOP = "auto_stop";
    static final String DICTATION_CLEANUP = "dictation_cleanup";
    static final String MODEL_LANGUAGE = "model_language";
    static final String DEVICE_LANGUAGE = "device_language";
    static final String MODEL_TRANSLATE = "model_translate";
    static final String ACTIVE_MODEL = "active_model";
    static final String MODEL_THREADS = "model_threads";
    static final String STREAM_CONTEXT_RIGHT = "stream_context_right";
    static final String HARDWARE_BACKEND = "hardware_backend";
    static final String CUSTOM_WORDS = "custom_words";
    static final String CUSTOM_WORDS_CANDIDATES = "custom_words_candidates";
    // Sidecar of custom_words: the entries the correction learner put
    // there (one per line, same text as the dictionary line). Java-only;
    // the Rust corrector never reads it, so the dictionary format the
    // corrector parses stays exactly as it was.
    static final String CUSTOM_WORDS_ORIGINS = "custom_words_origins";
    // The dictionary's second source: the terms list (one correct
    // spelling per line, no wrong side), edited by hand on the
    // Dictionary screen. The Rust corrector reads it directly and
    // merges it over custom_words; the final dictionary stage matches
    // the terms with the same phonetic rules as the pairs.
    static final String DICTIONARY_TERMS = "dictionary_terms";

    // Post-processing files owned by other stores (see class javadoc).
    static final String PP_LOCAL_MODEL = "pp_local_model";
    static final String PP_STYLE_CONTEXTS = "pp_style_contexts";
    static final String PP_ACTIVE_STYLE_CONTEXT = "pp_active_style_context";
    static final String PP_APP_PROFILES = "pp_app_profiles";
    static final String PP_API_KEY_ENC = "pp_api_key_enc";
    static final String PP_API_KEY_LEGACY = "pp_api_key";
    static final String PP_API_KEY_MIGRATED = "pp_api_key_migrated";

    // Optional cloud ASR (BYOK): engine choice, provider, endpoint and
    // model are plain markers; the API key file belongs to
    // SecureCredentialStore under its own name (see PP_API_KEY_ENC note).
    static final String CLOUD_ASR_ENGINE = "cloud_asr_engine";
    static final String CLOUD_ASR_PROVIDER = "cloud_asr_provider";
    static final String CLOUD_ASR_API_URL = "cloud_asr_api_url";
    static final String CLOUD_ASR_MODEL = "cloud_asr_model";
    static final String CLOUD_ASR_API_KEY_ENC = "cloud_asr_api_key_enc";

    // Subtitle, overlay, appearance and history files.
    static final String SUBTITLE_TRANSLATION_TARGET = "subtitle_translation_target";
    static final String SUBTITLE_SOURCE_LANGUAGE = "subtitle_source_language";
    static final String SUBTITLE_LINES = "subtitle_lines";
    static final String SUBTITLE_OVERLAY_Y = "subtitle_overlay_y";
    static final String FLOATING_BUBBLE_POS = "floating_bubble_pos";
    static final String FLOATING_SNOOZED = "floating_snoozed";
    static final String FLOATING_BUBBLE_MODE = "floating_bubble_mode";
    static final String FLOATING_TUTORIAL_SEEN = "floating_tutorial_seen";
    static final String THEME_MODE = "theme_mode";
    static final String APP_UI_LANGUAGE = "app_ui_language";
    static final String DICTATION_HISTORY = "dictation_history";
    static final String NOTES = "notes";
    static final String SNIPPETS = "snippets";

    static final String[] ALL = {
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
            PP_LOCAL_IDLE_UNLOAD
    };

    private MarkerStore() {
    }

    static boolean isKnown(String name) {
        if (name == null) return false;
        for (String known : ALL) if (known.equals(name)) return true;
        return false;
    }
}
