package com.marodriguezd.auratranscribe

/**
 * The refinement stage served by the on-device GGUF LLM
 * ({@code libaura_llm.so}): fully offline, no key, no network. This is
 * the stage a model pack installs &mdash; a local ASR model plus this
 * stage's companion LLM is the fully local combination of the pipeline.
 */
class LocalLlmRefinementStage : RefinementStage {

    override fun kind(): RefinementStage.Kind {
        return RefinementStage.Kind.LOCAL_LLM
    }

    override fun refine(
        processor: PostProcessor, rawText: String, context: DictationContext,
        forceRequest: Boolean, callback: PostProcessor.PostProcessCallback
    ) {
        processor.runLocalLlmRequest(rawText, context, callback, forceRequest)
    }
}
