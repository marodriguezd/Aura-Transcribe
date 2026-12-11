package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Pins the one provider-resolution point of the pipeline's refinement
 * stage: every provider id maps to exactly one {@link RefinementStage},
 * and the NONE stage keeps the outcomes an unavailable provider has
 * always produced (raw text for a dictation, a loud error for a forced
 * diagnostic run).
 */
public class RefinementStagesTest {

    /** Minimal settings stub: only the provider id varies. */
    static class StubSettings implements PostProcessor.PostProcessorSettings {
        String providerId = "custom";

        @Override
        public boolean isPostProcessSwitchedOn() {
            return true;
        }

        @Override
        public String getEffectiveApiUrl() {
            return "https://example.invalid/v1";
        }

        @Override
        public void readApiKey(java.util.concurrent.Executor callbackExecutor,
                               java.util.function.Consumer<ApiKeyRead> callback) {
            callbackExecutor.execute(() -> callback.accept(ApiKeyRead.loaded("test-key")));
        }

        @Override
        public String getModelName() {
            return "test-model";
        }

        @Override
        public String getActivePromptBody() {
            return "";
        }

        @Override
        public boolean isUsingDefaultBuiltInPromptForApp(String appPackage) {
            return false;
        }

        @Override
        public String getProviderId() {
            return providerId;
        }
    }

    @Test
    public void localProviderResolvesToTheLocalStage() {
        RefinementStage stage = RefinementStages.resolve(SettingsManager.PROVIDER_LOCAL_LLM);
        assertEquals(RefinementStage.Kind.LOCAL_LLM, stage.kind());
        assertTrue(stage instanceof LocalLlmRefinementStage);
    }

    @Test
    public void everyCataloguedCloudProviderResolvesToTheCloudStage() {
        // Registration of a future OpenAI-compatible provider is a
        // catalogue entry in SettingsManager.PROVIDERS and nothing else:
        // iterate the catalogue itself so a new entry is covered here
        // the moment it exists.
        for (SettingsManager.Provider provider : SettingsManager.PROVIDERS) {
            RefinementStage.Kind expected = SettingsManager.PROVIDER_LOCAL_LLM.equals(provider.id)
                    ? RefinementStage.Kind.LOCAL_LLM : RefinementStage.Kind.CLOUD;
            assertEquals("provider " + provider.id, expected,
                    RefinementStages.resolve(provider.id).kind());
        }
        assertTrue(RefinementStages.resolve("openai") instanceof CloudRefinementStage);
        assertTrue(RefinementStages.resolve("custom") instanceof CloudRefinementStage);
    }

    @Test
    public void unknownOrMissingProvidersResolveToTheNoneStage() {
        assertEquals(RefinementStage.Kind.NONE, RefinementStages.resolve(null).kind());
        assertEquals(RefinementStage.Kind.NONE, RefinementStages.resolve("").kind());
        // local_s1 was removed from the catalogue; its stale marker must
        // not resurrect a backend.
        assertEquals(RefinementStage.Kind.NONE, RefinementStages.resolve("local_s1").kind());
        assertEquals(RefinementStage.Kind.NONE, RefinementStages.resolve("does-not-exist").kind());
        assertTrue(RefinementStages.resolve("local_s1") instanceof NoRefinementStage);
    }

    @Test
    public void resolvedStagesAreSharedSingletons() {
        assertSame(RefinementStages.resolve("openai"), RefinementStages.resolve("groq"));
        assertSame(RefinementStages.resolve(SettingsManager.PROVIDER_LOCAL_LLM),
                RefinementStages.resolve(SettingsManager.PROVIDER_LOCAL_LLM));
        assertSame(RefinementStages.resolve(null), RefinementStages.resolve("local_s1"));
    }

    @Test
    public void noneStageDeliversTheRawTranscriptForAnOrdinaryDictation() {
        StubSettings settings = new StubSettings();
        settings.providerId = "local_s1";
        PostProcessor processor = new PostProcessor(settings, null, null, null);

        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();
        processor.process("texto crudo sin refinar", new PostProcessor.PostProcessCallback() {
            @Override public void onSuccess(String refinedText) {
                resultRef.set(refinedText);
            }

            @Override public void onError(String error) {
                errorRef.set(error);
            }
        });

        assertEquals("texto crudo sin refinar", resultRef.get());
        assertNull("an unavailable provider must not raise an error on process()",
                errorRef.get());
    }

    @Test
    public void noneStageFailsLoudlyForAForcedDiagnosticRun() {
        StubSettings settings = new StubSettings();
        settings.providerId = "local_s1";
        PostProcessor processor = new PostProcessor(settings, null, null, null);

        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();
        processor.testConnection(new PostProcessor.PostProcessCallback() {
            @Override public void onSuccess(String refinedText) {
                resultRef.set(refinedText);
            }

            @Override public void onError(String error) {
                errorRef.set(error);
            }
        });

        assertEquals(PostProcessor.UNAVAILABLE_PROVIDER_ERROR, errorRef.get());
        assertNull("the unchanged input must never be delivered as a refined result",
                resultRef.get());
    }
}
