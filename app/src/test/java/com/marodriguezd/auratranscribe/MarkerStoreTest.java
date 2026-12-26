package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MarkerStoreTest {

    @Test
    public void testMarkerNamesAreTheFrozenContract() {
        assertEquals(Arrays.asList(
                "pp_enabled",
                "pp_provider",
                "pp_api_url",
                "pp_model",
                "pp_prompt",
                "pp_prompt_profile",
                "pp_voice_edit",
                "pp_local_threads",
                "pp_local_ctx",
                "mic_mode",
                "auto_learn_words",
                "floating_text_field_scope",
                "pp_migrated",
                "auto_record",
                "select_transcription",
                "pause_audio",
                "stop_on_hide",
                "auto_stop",
                "dictation_cleanup",
                "model_language",
                "device_language",
                "model_translate",
                "active_model",
                "model_threads",
                "stream_context_right",
                "hardware_backend",
                "custom_words",
                "custom_words_candidates",
                "custom_words_origins",
                "pp_local_model",
                "pp_style_contexts",
                "pp_active_style_context",
                "pp_app_profiles",
                "pp_api_key_enc",
                "pp_api_key",
                "pp_api_key_migrated",
                "subtitle_translation_target",
                "subtitle_source_language",
                "subtitle_lines",
                "subtitle_overlay_y",
                "floating_bubble_pos",
                "floating_snoozed",
                "floating_bubble_mode",
                "floating_tutorial_seen",
                "theme_mode",
                "app_ui_language",
                "dictation_history",
                "notes",
                "snippets",
                "cloud_asr_engine",
                "cloud_asr_provider",
                "cloud_asr_api_url",
                "cloud_asr_model",
                "cloud_asr_api_key_enc",
                "dictionary_terms",
                "pp_local_idle_unload",
                "litert_backend"), Arrays.asList(MarkerStore.ALL));
    }

    @Test
    public void testKnownNames() {
        for (String name : MarkerStore.ALL) {
            assertTrue(name, MarkerStore.isKnown(name));
        }
        assertFalse(MarkerStore.isKnown("not_a_marker"));
        assertFalse(MarkerStore.isKnown(null));
    }
}
