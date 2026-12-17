package com.marodriguezd.auratranscribe

/**
 * One BYOK key per provider, shared between the two cloud surfaces.
 *
 * Post-processing and cloud ASR keep separate encrypted key stores
 * (different files, different histories — the post-processing store
 * carries the legacy migration and its tombstone, the cloud ASR store
 * does not). What this class shares is the *reading*: when one
 * surface has no key of its own and both surfaces are configured for
 * the same provider, the other surface's key serves, so the user
 * types a provider's key once instead of twice. Nothing is copied or
 * rewritten: each store keeps exactly what was saved into it, and a
 * key saved later into the empty store takes over for that surface.
 *
 * Sharing is deliberately narrow:
 *
 * - Only the named hosted providers present in both catalogues
 *   (`openai`, `groq`, `gemini`) share. Their endpoints are fixed, so
 *   the key can only ever go to the host it was entered for.
 * - `custom` never shares: the two custom endpoints are independent
 *   URLs, and a key entered for one server must not be sent to another.
 * - The fallback fills only an *absent* slot. An unreadable stored key
 *   stays unreadable — silently substituting another key would hide the
 *   corruption the UI needs to surface.
 */
object ByokKeySharing {

    private val SHARED_PROVIDER_IDS: Set<String> = setOf(
        CloudAsrProviders.PROVIDER_OPENAI,
        CloudAsrProviders.PROVIDER_GROQ,
        CloudAsrProviders.PROVIDER_GEMINI,
    )

    /** Both surfaces point at the same shareable provider. */
    @JvmStatic
    fun providersCoincide(postProcessProviderId: String?, cloudAsrProviderId: String?): Boolean =
        postProcessProviderId != null &&
            postProcessProviderId == cloudAsrProviderId &&
            SHARED_PROVIDER_IDS.contains(postProcessProviderId)

    /**
     * The effective read for a surface: its own key when it has one,
     * otherwise the other surface's key when it is loaded.
     */
    @JvmStatic
    fun withFallback(own: ApiKeyRead?, other: ApiKeyRead?): ApiKeyRead {
        if (own != null && own.status() != ApiKeyRead.Status.ABSENT) return own
        if (other != null && other.hasCredential()) return other
        return own ?: ApiKeyRead.absent()
    }
}
