package com.marodriguezd.auratranscribe;

/**
 * The one place that resolves a configured post-processing provider to
 * the {@link RefinementStage} that serves it.
 *
 * <p>Adding a provider never touches the pipeline:
 * <ul>
 *   <li>a new OpenAI-compatible endpoint is just a new entry in the
 *       {@link SettingsManager#PROVIDERS} catalogue &mdash; it resolves
 *       to the cloud stage automatically;</li>
 *   <li>a new <em>kind</em> of backend is a new {@link RefinementStage}
 *       implementation plus one branch in {@link #resolve(String)}.</li>
 * </ul>
 * Nothing else in the app maps provider ids to backends: the stages are
 * stateless (all state lives in {@link PostProcessor}, which is handed
 * to each call), so the resolved instances are shared singletons.
 */
final class RefinementStages {

    private static final RefinementStage NONE = new NoRefinementStage();
    private static final RefinementStage LOCAL_LLM = new LocalLlmRefinementStage();
    private static final RefinementStage CLOUD = new CloudRefinementStage();

    private RefinementStages() {
    }

    /**
     * Resolves a provider id from {@link SettingsManager} to its stage.
     * An id the catalogue does not list &mdash; a provider removed by an
     * app update, a stale marker, {@code null} &mdash; resolves to
     * {@link NoRefinementStage}: ordinary dictations deliver the raw
     * transcript and a forced diagnostic run reports the provider as
     * unavailable, exactly as the pre-stage routing did.
     */
    static RefinementStage resolve(String providerId) {
        if (SettingsManager.PROVIDER_LOCAL_LLM.equals(providerId)) return LOCAL_LLM;
        if (SettingsManager.isProviderAvailable(providerId)) return CLOUD;
        return NONE;
    }
}
