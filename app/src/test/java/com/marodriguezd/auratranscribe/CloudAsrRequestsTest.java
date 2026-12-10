package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Base64;

import okhttp3.Request;
import okio.Buffer;

public class CloudAsrRequestsTest {

    private static CloudAsrConfig config(String providerId, String languageTag) {
        CloudAsrProviders.Provider provider = CloudAsrProviders.providerById(providerId);
        return new CloudAsrConfig(provider,
                CloudAsrConfig.resolveBaseUrl(provider, "https://asr.example/v1"),
                CloudAsrConfig.resolveModel(provider, ""),
                "test-key-123", languageTag);
    }

    private static byte[] wav() {
        return WavEncoder.encode(new float[] {0f, 0.25f, -0.25f}, 16000);
    }

    // ------------------------------------------------------- OpenAI shape

    @Test
    public void openAiRequestIsMultipartWithModelAndBearerKey() throws Exception {
        Request request = CloudAsrRequests.build(
                config(CloudAsrProviders.PROVIDER_OPENAI, "es-ES"), wav());
        assertEquals("https://api.openai.com/v1/audio/transcriptions",
                request.url().toString());
        assertEquals("Bearer test-key-123", request.header("Authorization"));
        Buffer body = new Buffer();
        request.body().writeTo(body);
        String multipart = body.readUtf8();
        assertTrue(multipart.contains("name=\"model\""));
        assertTrue(multipart.contains("gpt-4o-transcribe"));
        assertTrue(multipart.contains("name=\"language\""));
        assertTrue(multipart.contains("name=\"file\"; filename=\"audio.wav\""));
    }

    @Test
    public void openAiParseReturnsTheTextField() throws Exception {
        assertEquals("Hola, esto es una prueba.",
                CloudAsrRequests.parseOpenAiTranscription(
                        "{\"text\":\"Hola, esto es una prueba.\"}"));
    }

    @Test
    public void openAiParseRejectsErrorBodiesAndRedactsKeys() {
        try {
            CloudAsrRequests.parseOpenAiTranscription(
                    "{\"error\":{\"message\":\"Invalid API key sk-live-secret-123456\"}}");
            fail("expected CloudAsrException");
        } catch (CloudAsrRequests.CloudAsrException e) {
            assertFalse(e.getMessage(), e.getMessage().contains("sk-live-secret"));
        }
    }

    @Test
    public void openAiParseRejectsEmptyTextAndGarbage() {
        for (String body : new String[] {"{\"text\":\"  \"}", "not json", ""}) {
            try {
                CloudAsrRequests.parseOpenAiTranscription(body);
                fail("expected CloudAsrException for: " + body);
            } catch (CloudAsrRequests.CloudAsrException expected) {
            }
        }
    }

    // ------------------------------------------------------- Gemini shape

    @Test
    public void geminiEndpointAndBodyCarryInlineAudio() throws Exception {
        CloudAsrConfig config = config(CloudAsrProviders.PROVIDER_GEMINI, "de-DE");
        byte[] wav = wav();
        Request request = CloudAsrRequests.build(config, wav);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-2.5-flash:generateContent", request.url().toString());
        assertEquals("test-key-123", request.header("x-goog-api-key"));

        JSONObject body = new JSONObject(CloudAsrRequests.buildGeminiBody(config, wav));
        JSONObject parts = body.getJSONArray("contents").getJSONObject(0);
        assertTrue(parts.getJSONArray("parts").getJSONObject(0)
                .getString("text").contains("\"de\""));
        JSONObject inline = parts.getJSONArray("parts").getJSONObject(1)
                .getJSONObject("inline_data");
        assertEquals("audio/wav", inline.getString("mime_type"));
        assertEquals(Base64.getEncoder().encodeToString(wav), inline.getString("data"));
    }

    @Test
    public void geminiParseConcatenatesPartTexts() throws Exception {
        String body = "{\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"Erster Teil \"},{\"text\":\"und zweiter.\"}]}}]}";
        assertEquals("Erster Teil und zweiter.",
                CloudAsrRequests.parseGeminiTranscription(body));
    }

    @Test
    public void geminiParseRejectsBlockedAndErrorResponses() {
        for (String body : new String[] {
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
                "{\"candidates\":[]}",
                "{\"error\":{\"message\":\"API key not valid\"}}"}) {
            try {
                CloudAsrRequests.parseGeminiTranscription(body);
                fail("expected CloudAsrException for: " + body);
            } catch (CloudAsrRequests.CloudAsrException expected) {
            }
        }
    }

    // ------------------------------------------------------------ limits

    @Test
    public void oversizedChunksAreRefusedBeforeUpload() {
        CloudAsrConfig gemini = config(CloudAsrProviders.PROVIDER_GEMINI, null);
        byte[] oversized = new byte[(int) gemini.provider.maxAudioBytes + 1];
        try {
            CloudAsrRequests.build(gemini, oversized);
            fail("expected CloudAsrException");
        } catch (CloudAsrRequests.CloudAsrException expected) {
        }
    }
}
