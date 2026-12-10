package com.marodriguezd.auratranscribe;

/**
 * Immutable snapshot of the cloud transcription configuration, resolved
 * on the credential lane (markers plus the decrypted API key) and handed
 * to {@link CloudAsrClient}. A config is only usable when
 * {@link #isConfigured()} holds; anything else means the surface must
 * fall back to the on-device engine and say so.
 */
final class CloudAsrConfig {
    final CloudAsrProviders.Provider provider;
    final String baseUrl;
    final String model;
    final String apiKey;
    /** BCP-47 tag from the {@code model_language} marker, or null. */
    final String languageTag;

    CloudAsrConfig(CloudAsrProviders.Provider provider, String baseUrl, String model,
                   String apiKey, String languageTag) {
        this.provider = provider;
        this.baseUrl = baseUrl != null ? baseUrl.trim() : "";
        this.model = model != null ? model.trim() : "";
        this.apiKey = apiKey != null ? apiKey : "";
        this.languageTag = languageTag;
    }

    boolean isConfigured() {
        return provider != null
                && !baseUrl.isEmpty()
                && !model.isEmpty()
                && !apiKey.trim().isEmpty();
    }

    /** The provider's preset base URL, or the user's for custom. */
    static String resolveBaseUrl(CloudAsrProviders.Provider provider, String customUrl) {
        if (provider == null) return "";
        if (provider.baseUrl != null) return provider.baseUrl;
        return customUrl != null ? customUrl.trim() : "";
    }

    /** The stored model name, or the provider's default when unset. */
    static String resolveModel(CloudAsrProviders.Provider provider, String storedModel) {
        if (storedModel != null && !storedModel.trim().isEmpty()) return storedModel.trim();
        return provider != null ? provider.defaultModel : "";
    }
}
