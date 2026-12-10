package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CredentialRedactionTest {

    @Test
    public void aBearerTokenIsRedacted() {
        assertEquals("Bearer [redacted] rejected",
                CredentialRedaction.redact("Bearer abc123 rejected"));
        assertEquals("Bearer [redacted] rejected",
                CredentialRedaction.redact("bearer   abc123 rejected"));
    }

    @Test
    public void anApiKeyShapedValueIsRedacted() {
        assertEquals("key [redacted] invalid",
                CredentialRedaction.redact("key sk-live_abc-123 invalid"));
    }

    @Test
    public void aGroqKeyIsRedacted() {
        assertEquals("auth failed for [redacted] on this account",
                CredentialRedaction.redact(
                        "auth failed for gsk_AbC123-_xyz on this account"));
    }

    @Test
    public void anOpenRouterKeyIsRedacted() {
        assertEquals("[redacted] was rejected",
                CredentialRedaction.redact("sk-or-v1-0123456789abcdef was rejected"));
    }

    @Test
    public void aLabelledApiKeyValueIsRedacted() {
        assertEquals("provider said api_key: [redacted] is wrong",
                CredentialRedaction.redact(
                        "provider said api_key: abcdef0123456789XYZ is wrong"));
        assertEquals("api-key=[redacted] expired",
                CredentialRedaction.redact("api-key=ZWxhZGRpbjpvcGVuIHNlc2FtZQ expired"));
    }

    @Test
    public void aShortWordAfterAnApiKeyLabelIsNotRedacted() {
        assertEquals("api key: invalid",
                CredentialRedaction.redact("api key: invalid"));
        assertEquals("your api_key is missing",
                CredentialRedaction.redact("your api_key is missing"));
    }

    @Test
    public void whitespaceCollapses() {
        assertEquals("bad request",
                CredentialRedaction.redact("  bad \n\t request  "));
    }

    @Test
    public void aLongMessageIsTruncated() {
        StringBuilder longMessage = new StringBuilder();
        for (int i = 0; i < 20; i++) longMessage.append("0123456789");
        String redacted = CredentialRedaction.redact(longMessage.toString());
        assertEquals(181, redacted.length());
        assertEquals("0123456789", longMessage.substring(0, 10));
        assertEquals("…", redacted.substring(180));
    }

    @Test
    public void aShortSafeMessageIsKept() {
        assertEquals("model not loaded", CredentialRedaction.redact("model not loaded"));
    }

    @Test
    public void nothingAtAllStaysEmpty() {
        assertEquals("", CredentialRedaction.redact(null));
        assertEquals("", CredentialRedaction.redact("   "));
    }
}
