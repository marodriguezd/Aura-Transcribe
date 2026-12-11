package com.marodriguezd.auratranscribe;

/**
 * The refinement stage served by a cloud provider: any
 * OpenAI-compatible endpoint from the {@link SettingsManager#PROVIDERS}
 * catalogue, called with the user's own API key (BYOK). Which provider
 * &mdash; and therefore which URL and model &mdash; is read from the
 * settings when the request runs, so every catalogue provider shares
 * this one stage.
 */
final class CloudRefinementStage implements RefinementStage {

    @Override
    public Kind kind() {
        return Kind.CLOUD;
    }

    @Override
    public void refine(PostProcessor processor, String rawText, DictationContext context,
                       boolean forceRequest, PostProcessor.PostProcessCallback callback) {
        processor.runCloudStage(rawText, context, callback, forceRequest);
    }
}
