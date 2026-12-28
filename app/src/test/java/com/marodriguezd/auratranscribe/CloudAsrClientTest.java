package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;

/**
 * End-to-end shape of the cloud client against a local mock server:
 * the request that leaves and the transcript that comes back, for both
 * provider shapes, plus the failure the file surface falls back on.
 */
public class CloudAsrClientTest {

    private MockWebServer server;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() throws Exception {
        server.close();
    }

    private CloudAsrConfig config(String providerId) {
        CloudAsrProviders.Provider provider = CloudAsrProviders.providerById(providerId);
        String base = CloudAsrProviders.PROVIDER_GEMINI.equals(providerId)
                ? server.url("/v1beta").toString()
                : server.url("/v1").toString();
        return new CloudAsrConfig(provider, base,
                CloudAsrConfig.resolveModel(provider, ""), "test-key-123", null);
    }

    private static byte[] wav() {
        return WavEncoder.encode(new float[] {0f, 0.1f}, 16000);
    }

    @Test
    public void openAiRoundTrip() throws Exception {
        server.enqueue(new MockResponse.Builder()
                .setHeader("Content-Type", "application/json")
                .body("{\"text\":\"transcribed by the mock\"}").build());
        String text = new CloudAsrClient(config(CloudAsrProviders.PROVIDER_OPENAI))
                .transcribe(wav());
        assertEquals("transcribed by the mock", text);
        RecordedRequest request = server.takeRequest();
        assertEquals("POST", request.getMethod());
        assertTrue(request.getTarget(), request.getTarget().endsWith("/audio/transcriptions"));
        assertEquals("Bearer test-key-123", request.getHeaders().get("Authorization"));
    }

    @Test
    public void geminiRoundTrip() throws Exception {
        server.enqueue(new MockResponse.Builder()
                .setHeader("Content-Type", "application/json")
                .body("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"gemini text\"}]}}]}").build());
        String text = new CloudAsrClient(config(CloudAsrProviders.PROVIDER_GEMINI))
                .transcribe(wav());
        assertEquals("gemini text", text);
        RecordedRequest request = server.takeRequest();
        assertTrue(request.getTarget(),
                request.getTarget().contains(":generateContent"));
        assertEquals("test-key-123", request.getHeaders().get("x-goog-api-key"));
    }

    @Test
    public void httpFailureSurfacesAsCloudAsrException() {
        server.enqueue(new MockResponse.Builder().code(401)
                .body("{\"error\":{\"message\":\"bad key\"}}").build());
        try {
            new CloudAsrClient(config(CloudAsrProviders.PROVIDER_OPENAI)).transcribe(wav());
            fail("expected CloudAsrException");
        } catch (CloudAsrRequests.CloudAsrException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("401"));
        }
    }

    @Test
    public void unconfiguredConfigFailsBeforeAnyRequest() {
        CloudAsrProviders.Provider openAi =
                CloudAsrProviders.providerById(CloudAsrProviders.PROVIDER_OPENAI);
        CloudAsrConfig unconfigured = new CloudAsrConfig(
                openAi, "https://api.openai.com/v1", "gpt-4o-transcribe", "", null);
        try {
            new CloudAsrClient(unconfigured).transcribe(wav());
            fail("expected CloudAsrException");
        } catch (CloudAsrRequests.CloudAsrException expected) {
        }
        assertEquals(0, server.getRequestCount());
    }
}
