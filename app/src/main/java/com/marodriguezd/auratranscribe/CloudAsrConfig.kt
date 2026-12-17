package com.marodriguezd.auratranscribe

/**
 * Immutable snapshot of the cloud transcription configuration, resolved
 * on the credential lane (markers plus the decrypted API key) and handed
 * to [CloudAsrClient]. A config is only usable when [isConfigured] holds;
 * anything else means the surface must fall back to the on-device engine
 * and say so.
 */
class CloudAsrConfig(
    @JvmField val provider: CloudAsrProviders.Provider?,
    baseUrl: String?,
    model: String?,
    apiKey: String?,
    /** BCP-47 tag from the `model_language` marker, or null. */
    @JvmField val languageTag: String?,
) {
    @JvmField
    val baseUrl: String = baseUrl?.trim() ?: ""

    @JvmField
    val model: String = model?.trim() ?: ""

    @JvmField
    val apiKey: String = apiKey ?: ""

    fun isConfigured(): Boolean =
        provider != null &&
            baseUrl.isNotEmpty() &&
            model.isNotEmpty() &&
            apiKey.trim().isNotEmpty()

    companion object {
        /** The provider's preset base URL, or the user's for custom. */
        @JvmStatic
        fun resolveBaseUrl(provider: CloudAsrProviders.Provider?, customUrl: String?): String {
            if (provider == null) return ""
            if (provider.baseUrl != null) return provider.baseUrl
            return customUrl?.trim() ?: ""
        }

        /** The stored model name, or the provider's default when unset. */
        @JvmStatic
        fun resolveModel(provider: CloudAsrProviders.Provider?, storedModel: String?): String {
            if (storedModel != null && storedModel.trim().isNotEmpty()) return storedModel.trim()
            return provider?.defaultModel ?: ""
        }
    }
}
