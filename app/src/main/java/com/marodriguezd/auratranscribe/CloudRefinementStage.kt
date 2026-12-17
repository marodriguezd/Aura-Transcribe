package com.marodriguezd.auratranscribe

/**
 * The refinement stage served by a cloud provider: any
 * OpenAI-compatible endpoint from the {@link SettingsManager#PROVIDERS}
 * catalogue, called with the user's own API key (BYOK). Which provider
 * &mdash; and therefore which URL and model &mdash; is read from the
 * settings when the request runs, so every catalogue provider shares
 * this one stage.
 */
class CloudRefinementStage : RefinementStage {

    override fun kind(): RefinementStage.Kind {
        return RefinementStage.Kind.CLOUD
    }

    override fun refine(
        processor: PostProcessor, rawText: String, context: DictationContext,
        forceRequest: Boolean, callback: PostProcessor.PostProcessCallback
    ) {
        processor.runCloudStage(rawText, context, callback, forceRequest)
    }
}
