package dev.notune.transcribe;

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
    static final String MIC_MODE = "mic_mode";
    static final String AUTO_LEARN_WORDS = "auto_learn_words";
    static final String FLOATING_FIELD_SCOPE = "floating_text_field_scope";
    static final String MIGRATION_SENTINEL = "pp_migrated";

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
            MIGRATION_SENTINEL
    };

    private MarkerStore() {
    }

    static boolean isKnown(String name) {
        if (name == null) return false;
        for (String known : ALL) {
            if (known.equals(name)) return true;
        }
        return false;
    }
}
