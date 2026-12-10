package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CloudAsrProvidersTest {

    @Test
    public void catalogueCoversBothShapes() {
        assertEquals(CloudAsrProviders.Shape.OPENAI_TRANSCRIPTIONS,
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_OPENAI).shape);
        assertEquals(CloudAsrProviders.Shape.OPENAI_TRANSCRIPTIONS,
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_GROQ).shape);
        assertEquals(CloudAsrProviders.Shape.GEMINI_GENERATE_CONTENT,
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_GEMINI).shape);
        assertTrue(CloudAsrProviders.isProviderAvailable(CloudAsrProviders.PROVIDER_CUSTOM));
        assertFalse(CloudAsrProviders.isProviderAvailable("nope"));
        assertFalse(CloudAsrProviders.isProviderAvailable(null));
    }

    @Test
    public void unknownProviderFallsBackToCustom() {
        assertSame(CloudAsrProviders.PROVIDERS[CloudAsrProviders.PROVIDERS.length - 1],
                CloudAsrProviders.providerById("nope"));
    }

    @Test
    public void everyProviderHasAPositiveSizeLimit() {
        for (CloudAsrProviders.Provider p : CloudAsrProviders.PROVIDERS) {
            assertTrue(p.id, p.maxAudioBytes > 0);
            assertFalse(p.id, p.defaultModel == null);
        }
        // A 30-second 16 kHz mono WAV chunk (~1 MB) fits every provider.
        long chunk = 44 + 30L * 16000 * 2;
        for (CloudAsrProviders.Provider p : CloudAsrProviders.PROVIDERS) {
            assertTrue(p.id, chunk < p.maxAudioBytes);
        }
    }

    @Test
    public void configResolutionUsesPresetsAndDefaults() {
        CloudAsrProviders.Provider openAi =
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_OPENAI);
        assertEquals("https://api.openai.com/v1",
                CloudAsrConfig.resolveBaseUrl(openAi, "https://ignored.example/v1"));
        assertEquals("gpt-4o-transcribe", CloudAsrConfig.resolveModel(openAi, ""));
        assertEquals("whisper-1", CloudAsrConfig.resolveModel(openAi, " whisper-1 "));

        CloudAsrProviders.Provider custom =
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_CUSTOM);
        assertEquals("https://asr.example/v1",
                CloudAsrConfig.resolveBaseUrl(custom, " https://asr.example/v1 "));
        assertEquals("", CloudAsrConfig.resolveBaseUrl(custom, null));
    }

    @Test
    public void configIsConfiguredOnlyWhenComplete() {
        CloudAsrProviders.Provider openAi =
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_OPENAI);
        assertTrue(new CloudAsrConfig(openAi, "https://api.openai.com/v1",
                "gpt-4o-transcribe", "sk-test", null).isConfigured());
        assertFalse(new CloudAsrConfig(openAi, "https://api.openai.com/v1",
                "gpt-4o-transcribe", "", null).isConfigured());
        assertFalse(new CloudAsrConfig(openAi, "https://api.openai.com/v1",
                "", "sk-test", null).isConfigured());
        assertFalse(new CloudAsrConfig(openAi, "",
                "gpt-4o-transcribe", "sk-test", null).isConfigured());
        assertFalse(new CloudAsrConfig(null, "https://api.openai.com/v1",
                "gpt-4o-transcribe", "sk-test", null).isConfigured());
    }

    @Test
    public void languageOnlyReducesTagsAndDropsAuto() {
        assertEquals("es", CloudAsrRequests.languageOnly("es-ES"));
        assertEquals("en", CloudAsrRequests.languageOnly("en"));
        assertEquals("zh", CloudAsrRequests.languageOnly("zh-CN"));
        assertNull(CloudAsrRequests.languageOnly("auto"));
        assertNull(CloudAsrRequests.languageOnly(""));
        assertNull(CloudAsrRequests.languageOnly(null));
    }
}
