package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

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
        server.shutdown();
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
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("{\"text\":\"transcribed by the mock\"}"));
        String text = new CloudAsrClient(config(CloudAsrProviders.PROVIDER_OPENAI))
                .transcribe(wav());
        assertEquals("transcribed by the mock", text);
        RecordedRequest request = server.takeRequest();
        assertEquals("POST", request.getMethod());
        assertTrue(request.getPath(), request.getPath().endsWith("/audio/transcriptions"));
        assertEquals("Bearer test-key-123", request.getHeader("Authorization"));
    }

    @Test
    public void geminiRoundTrip() throws Exception {
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"gemini text\"}]}}]}"));
        String text = new CloudAsrClient(config(CloudAsrProviders.PROVIDER_GEMINI))
                .transcribe(wav());
        assertEquals("gemini text", text);
        RecordedRequest request = server.takeRequest();
        assertTrue(request.getPath(),
                request.getPath().contains(":generateContent"));
        assertEquals("test-key-123", request.getHeader("x-goog-api-key"));
    }

    @Test
    public void httpFailureSurfacesAsCloudAsrException() {
        server.enqueue(new MockResponse().setResponseCode(401)
                .setBody("{\"error\":{\"message\":\"bad key\"}}"));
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
