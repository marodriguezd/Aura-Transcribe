package com.marodriguezd.auratranscribe;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Synchronous cloud transcription over OkHttp. Runs entirely on the
 * caller's background thread (the file-decode thread); the one in-flight
 * call can be cancelled through {@link #cancelInFlight()} when the
 * owning operation is invalidated.
 *
 * <p>Every failure — network, HTTP status, unparseable reply, empty
 * transcript — surfaces as a {@link CloudAsrRequests.CloudAsrException}
 * with a credential-free diagnostic, so the caller can fall back to the
 * on-device engine and tell the user it did.
 */
final class CloudAsrClient {
    private static final int CONNECT_TIMEOUT_SECONDS = 30;
    private static final int WRITE_TIMEOUT_SECONDS = 60;
    private static final int READ_TIMEOUT_SECONDS = 120;
    private static final int CALL_TIMEOUT_SECONDS = 180;
    private static final int MAX_RESPONSE_BODY_BYTES = 1024 * 1024;

    private final CloudAsrConfig config;
    private final OkHttpClient client;
    private volatile Call inFlight;

    CloudAsrClient(CloudAsrConfig config) {
        this(config, buildClient());
    }

    CloudAsrClient(CloudAsrConfig config, OkHttpClient client) {
        this.config = config;
        this.client = client;
    }

    private static OkHttpClient buildClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();
    }

    void cancelInFlight() {
        Call call = inFlight;
        if (call != null) call.cancel();
    }

    /** Transcribes one WAV chunk; never returns an empty transcript. */
    String transcribe(byte[] wav) throws CloudAsrRequests.CloudAsrException {
        if (!config.isConfigured()) {
            throw new CloudAsrRequests.CloudAsrException("cloud transcription is not configured");
        }
        Request request = CloudAsrRequests.build(config, wav);
        Call call = client.newCall(request);
        inFlight = call;
        try (Response response = call.execute()) {
            String body = readBodyBounded(response);
            if (!response.isSuccessful()) {
                throw new CloudAsrRequests.CloudAsrException(
                        HttpErrorText.format(response.code(),
                                HttpErrorText.withDetail(
                                        HttpErrorText.statusMessage(response.code()),
                                        providerErrorDetail(body))));
            }
            return config.provider.shape == CloudAsrProviders.Shape.GEMINI_GENERATE_CONTENT
                    ? CloudAsrRequests.parseGeminiTranscription(body)
                    : CloudAsrRequests.parseOpenAiTranscription(body);
        } catch (IOException e) {
            throw new CloudAsrRequests.CloudAsrException(
                    "cloud transcription request failed (" + e.getClass().getSimpleName() + ")");
        } finally {
            if (inFlight == call) inFlight = null;
        }
    }

    private static String readBodyBounded(Response response) throws IOException {
        ResponseBody body = response.body();
        if (body == null) return "";
        if (body.contentLength() > MAX_RESPONSE_BODY_BYTES) {
            throw new IOException("provider response too large");
        }
        String text = body.string();
        return text.length() > MAX_RESPONSE_BODY_BYTES
                ? text.substring(0, MAX_RESPONSE_BODY_BYTES) : text;
    }

    /** Best-effort provider error detail for the diagnostic, redacted. */
    private static String providerErrorDetail(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            org.json.JSONObject root = new org.json.JSONObject(body);
            String openAi = CloudAsrRequests.openAiErrorMessage(root);
            if (openAi != null) return openAi;
            org.json.JSONObject error = root.optJSONObject("error");
            if (error != null) {
                return CredentialRedaction.redact(error.optString("message", ""));
            }
        } catch (org.json.JSONException ignored) {
        }
        return "";
    }
}
