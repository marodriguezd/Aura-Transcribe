package com.marodriguezd.auratranscribe;

/**
 * The refinement stage served by the on-device GGUF LLM
 * ({@code libaura_llm.so}): fully offline, no key, no network. This is
 * the stage a model pack installs &mdash; a local ASR model plus this
 * stage's companion LLM is the fully local combination of the pipeline.
 */
final class LocalLlmRefinementStage implements RefinementStage {

    @Override
    public Kind kind() {
        return Kind.LOCAL_LLM;
    }

    @Override
    public void refine(PostProcessor processor, String rawText, DictationContext context,
                       boolean forceRequest, PostProcessor.PostProcessCallback callback) {
        processor.runLocalLlmRequest(rawText, context, callback, forceRequest);
    }
}
