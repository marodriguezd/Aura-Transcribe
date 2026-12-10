package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure tests for {@link LanEndpointPolicy}: Android 17 gates LAN
 * connections behind ACCESS_LOCAL_NETWORK, so the post-processing
 * settings screen must know exactly which configured base URLs are LAN
 * endpoints — loopback exempt, public endpoints never flagged.
 */
public class LanEndpointPolicyTest {

    @Test
    public void privateIpv4RangesAreLocalNetwork() {
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://192.168.1.50:11434/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://10.0.0.5:8080/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("https://172.16.0.9/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("https://172.31.255.254/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://169.254.10.20/v1"));
    }

    @Test
    public void publicIpv4AddressesAreNotLocalNetwork() {
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://8.8.8.8/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://172.32.0.9/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://192.169.0.1/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://11.0.0.5/v1"));
    }

    @Test
    public void loopbackIsExempt() {
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://localhost:11434/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://127.0.0.1:11434/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://127.10.20.30/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://[::1]:11434/v1"));
        assertTrue(LanEndpointPolicy.isLoopbackHost("localhost"));
        assertTrue(LanEndpointPolicy.isLoopbackHost("127.0.0.1"));
        assertFalse(LanEndpointPolicy.isLoopbackHost("192.168.1.1"));
    }

    @Test
    public void providerAndPublicHostsAreNotLocalNetwork() {
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://api.openai.com/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://api.groq.com/openai/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("https://openrouter.ai/api/v1"));
    }

    @Test
    public void mdnsNamesAreLocalNetwork() {
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://my-pc.local:11434/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://ollama.local/v1"));
    }

    @Test
    public void privateIpv6RangesAreLocalNetwork() {
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://[fd00::1234]:8080/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://[fe80::1%25wlan0]:8080/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://[::ffff:192.168.0.10]/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://[2606:4700:4700::1111]/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://[::ffff:8.8.8.8]/v1"));
    }

    @Test
    public void userinfoAndMissingSchemeStillParse() {
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("http://user:pass@192.168.0.2:8080/v1"));
        assertTrue(LanEndpointPolicy.isLocalNetworkUrl("192.168.0.2:8080/v1"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("api.example.com:8080/v1"));
    }

    @Test
    public void emptyAndGarbageUrlsAreNotLocalNetwork() {
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl(null));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl(""));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("   "));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("http://"));
        assertFalse(LanEndpointPolicy.isLocalNetworkUrl("not a url"));
    }
}
