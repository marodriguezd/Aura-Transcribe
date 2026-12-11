package com.marodriguezd.auratranscribe;

/**
 * The explicit off stage of the pipeline: no backend refines the
 * transcript. It serves requests whose configured provider id is not in
 * the {@link SettingsManager#PROVIDERS} catalogue &mdash; typically a
 * provider an app update removed, with its id still in the settings
 * marker. An ordinary dictation delivers the raw transcript unchanged
 * (silently refining nothing is the honest outcome; pretending to
 * refine would be worse), while a forced diagnostic run fails loudly
 * with {@link PostProcessor#UNAVAILABLE_PROVIDER_ERROR} so a stale
 * configuration is visible in the settings screen instead of sending
 * traffic to a provider that no longer exists.
 */
final class NoRefinementStage implements RefinementStage {

    @Override
    public Kind kind() {
        return Kind.NONE;
    }

    @Override
    public void refine(PostProcessor processor, String rawText, DictationContext context,
                       boolean forceRequest, PostProcessor.PostProcessCallback callback) {
        processor.runUnavailableStage(rawText, callback, forceRequest);
    }
}
