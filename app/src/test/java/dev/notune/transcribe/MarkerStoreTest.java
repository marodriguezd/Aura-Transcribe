package dev.notune.transcribe;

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
                "pp_migrated"), Arrays.asList(MarkerStore.ALL));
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
