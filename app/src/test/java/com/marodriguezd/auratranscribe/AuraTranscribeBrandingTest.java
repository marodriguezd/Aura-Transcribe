package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JVM unit test validating Aura Transcribe core branding, constants,
 * audio routing modes, and AI provider configurations.
 */
public class AuraTranscribeBrandingTest {

    @Test
    public void testAudioInputModesConstants() {
        assertEquals("auto", AudioDeviceManager.MIC_MODE_AUTO);
        assertEquals("bluetooth", AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY);
        assertEquals("builtin", AudioDeviceManager.MIC_MODE_BUILTIN_ONLY);
    }

    @Test
    public void testPostProcessorProvidersIntegrity() {
        assertNotNull(SettingsManager.PROVIDERS);
        assertTrue(SettingsManager.PROVIDERS.length >= 4);

        for (SettingsManager.Provider p : SettingsManager.PROVIDERS) {
            assertTrue("Removed local_s1 placeholder must not be listed",
                    !"local_s1".equals(p.id));
            assertTrue(SettingsManager.isProviderAvailable(p.id));
        }

        // Verify Groq provider preset
        SettingsManager.Provider groq = SettingsManager.providerById("groq");
        assertNotNull(groq);
        assertEquals("https://api.groq.com/openai/v1", groq.baseUrl);

        // Verify the native Gemini, Anthropic and DeepSeek presets
        SettingsManager.Provider gemini = SettingsManager.providerById("gemini");
        assertNotNull(gemini);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", gemini.baseUrl);
        assertEquals("gemini-3.8-flash", gemini.defaultModel);

        SettingsManager.Provider anthropic = SettingsManager.providerById("anthropic");
        assertNotNull(anthropic);
        assertEquals("https://api.anthropic.com/v1", anthropic.baseUrl);
        assertEquals("claude-haiku-4-5", anthropic.defaultModel);

        SettingsManager.Provider deepseek = SettingsManager.providerById("deepseek");
        assertNotNull(deepseek);
        assertEquals("https://api.deepseek.com/v1", deepseek.baseUrl);
        assertEquals("deepseek-chat", deepseek.defaultModel);
    }

    @Test
    public void testPromptProfileIdentifiers() {
        // The catalogue is the built-in default, the Formal / Casual / Very
        // casual / Excited presets and the prompts the user creates. Every
        // shipped id is a reserved name shared by the settings layer and the
        // on-disk store, so a file written under one is that prompt's
        // override, never a profile.
        assertEquals("default", SettingsManager.PROMPT_DEFAULT_ID);
        assertEquals(SettingsManager.PROMPT_DEFAULT_ID, PromptProfiles.DEFAULT_ID);
        assertEquals("formal", SettingsManager.PROMPT_FORMAL_ID);
        assertEquals(SettingsManager.PROMPT_FORMAL_ID, PromptProfiles.FORMAL_ID);
        assertEquals("casual", SettingsManager.PROMPT_CASUAL_ID);
        assertEquals(SettingsManager.PROMPT_CASUAL_ID, PromptProfiles.CASUAL_ID);
        assertEquals("very casual", SettingsManager.PROMPT_VERY_CASUAL_ID);
        assertEquals(SettingsManager.PROMPT_VERY_CASUAL_ID, PromptProfiles.VERY_CASUAL_ID);
        assertEquals("excited", SettingsManager.PROMPT_EXCITED_ID);
        assertEquals(SettingsManager.PROMPT_EXCITED_ID, PromptProfiles.EXCITED_ID);
        assertEquals("pp_prompts", PromptProfiles.DIR_NAME);
    }

    @Test
    public void testAdaptiveIconAndImeBranding() {
        java.io.File bgFile = new java.io.File("src/main/res/drawable/ic_launcher_background.xml");
        java.io.File fgFile = new java.io.File("src/main/res/drawable/ic_launcher_foreground.xml");
        java.io.File monoFile = new java.io.File("src/main/res/drawable/ic_launcher_monochrome.xml");
        java.io.File launcherFile = new java.io.File("src/main/res/mipmap-anydpi-v26/ic_launcher.xml");
        java.io.File methodFile = new java.io.File("src/main/res/xml/method.xml");

        // When running from project root or app submodule, verify existence
        if (new java.io.File("app").exists()) {
            bgFile = new java.io.File("app/" + bgFile.getPath());
            fgFile = new java.io.File("app/" + fgFile.getPath());
            monoFile = new java.io.File("app/" + monoFile.getPath());
            launcherFile = new java.io.File("app/" + launcherFile.getPath());
            methodFile = new java.io.File("app/" + methodFile.getPath());
        }

        assertTrue(bgFile.exists());
        assertTrue(fgFile.exists());
        assertTrue(monoFile.exists());
        assertTrue(launcherFile.exists());
        assertTrue(methodFile.exists());
    }
}
