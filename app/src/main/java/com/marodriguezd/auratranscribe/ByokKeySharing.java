package com.marodriguezd.auratranscribe;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * One BYOK key per provider, shared between the two cloud surfaces.
 *
 * Post-processing and cloud ASR keep separate encrypted key stores
 * (different files, different histories — the post-processing store
 * carries the legacy migration and its tombstone, the cloud ASR store
 * does not). What this class shares is the <em>reading</em>: when one
 * surface has no key of its own and both surfaces are configured for
 * the same provider, the other surface's key serves, so the user
 * types a provider's key once instead of twice. Nothing is copied or
 * rewritten: each store keeps exactly what was saved into it, and a
 * key saved later into the empty store takes over for that surface.
 *
 * Sharing is deliberately narrow:
 *
 * <ul>
 *   <li>Only the named hosted providers present in both catalogues
 *       ({@code openai}, {@code groq}, {@code gemini}) share. Their
 *       endpoints are fixed, so the key can only ever go to the host
 *       it was entered for.</li>
 *   <li>{@code custom} never shares: the two custom endpoints are
 *       independent URLs, and a key entered for one server must not be
 *       sent to another.</li>
 *   <li>The fallback fills only an <em>absent</em> slot. An unreadable
 *       stored key stays unreadable — silently substituting another
 *       key would hide the corruption the UI needs to surface.</li>
 * </ul>
 */
final class ByokKeySharing {

    private static final Set<String> SHARED_PROVIDER_IDS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    CloudAsrProviders.PROVIDER_OPENAI,
                    CloudAsrProviders.PROVIDER_GROQ,
                    CloudAsrProviders.PROVIDER_GEMINI)));

    private ByokKeySharing() {
    }

    /** Both surfaces point at the same shareable provider. */
    static boolean providersCoincide(String postProcessProviderId, String cloudAsrProviderId) {
        return postProcessProviderId != null
                && postProcessProviderId.equals(cloudAsrProviderId)
                && SHARED_PROVIDER_IDS.contains(postProcessProviderId);
    }

    /**
     * The effective read for a surface: its own key when it has one,
     * otherwise the other surface's key when it is loaded.
     */
    static ApiKeyRead withFallback(ApiKeyRead own, ApiKeyRead other) {
        if (own != null && own.status() != ApiKeyRead.Status.ABSENT) return own;
        if (other != null && other.hasCredential()) return other;
        return own != null ? own : ApiKeyRead.absent();
    }
}
