package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The shared-BYOK-key rules (1.2, piece 2.3): one key per provider
 * serves post-processing and cloud ASR when the provider coincides,
 * without either encrypted store being copied or rewritten.
 */
public class ByokKeySharingTest {

    @Test
    public void namedHostedProvidersCoincideWithThemselves() {
        assertTrue(ByokKeySharing.providersCoincide("openai", "openai"));
        assertTrue(ByokKeySharing.providersCoincide("groq", "groq"));
        assertTrue(ByokKeySharing.providersCoincide("gemini", "gemini"));
    }

    @Test
    public void differentProvidersNeverCoincide() {
        assertFalse(ByokKeySharing.providersCoincide("openai", "groq"));
        assertFalse(ByokKeySharing.providersCoincide("groq", "gemini"));
        assertFalse(ByokKeySharing.providersCoincide("gemini", "openai"));
    }

    @Test
    public void customNeverSharesBecauseTheEndpointsAreIndependent() {
        assertFalse(ByokKeySharing.providersCoincide("custom", "custom"));
    }

    @Test
    public void nonCloudProvidersNeverShare() {
        assertFalse(ByokKeySharing.providersCoincide("local_llm", "local_llm"));
        assertFalse(ByokKeySharing.providersCoincide("ollama", "ollama"));
        assertFalse(ByokKeySharing.providersCoincide("anthropic", "anthropic"));
        assertFalse(ByokKeySharing.providersCoincide(null, "openai"));
        assertFalse(ByokKeySharing.providersCoincide("openai", null));
        assertFalse(ByokKeySharing.providersCoincide(null, null));
    }

    @Test
    public void ownLoadedKeyAlwaysWins() {
        ApiKeyRead own = ApiKeyRead.loaded("sk-own");
        ApiKeyRead other = ApiKeyRead.loaded("sk-other");
        assertSame(own, ByokKeySharing.withFallback(own, other));
    }

    @Test
    public void absentOwnKeyFallsBackToTheOtherSurfacesKey() {
        ApiKeyRead other = ApiKeyRead.loaded("sk-other");
        ApiKeyRead resolved = ByokKeySharing.withFallback(ApiKeyRead.absent(), other);
        assertEquals(ApiKeyRead.Status.LOADED, resolved.status());
        assertEquals("sk-other", resolved.key());
    }

    @Test
    public void absentEverywhereStaysAbsent() {
        ApiKeyRead resolved = ByokKeySharing.withFallback(
                ApiKeyRead.absent(), ApiKeyRead.absent());
        assertEquals(ApiKeyRead.Status.ABSENT, resolved.status());
    }

    @Test
    public void unreadableOwnKeyIsNeverMaskedByTheFallback() {
        ApiKeyRead own = ApiKeyRead.unreadable();
        ApiKeyRead other = ApiKeyRead.loaded("sk-other");
        assertSame(own, ByokKeySharing.withFallback(own, other));
    }

    @Test
    public void unreadableOtherKeyDoesNotFillAnAbsentSlot() {
        ApiKeyRead resolved = ByokKeySharing.withFallback(
                ApiKeyRead.absent(), ApiKeyRead.unreadable());
        assertEquals(ApiKeyRead.Status.ABSENT, resolved.status());
    }
}
