package com.marodriguezd.auratranscribe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;

/**
 * Request building and response parsing for the cloud transcription
 * providers. Everything here is pure (no network, no Android runtime)
 * so both shapes are covered by JVM unit tests with canned provider
 * responses.
 *
 * <p>Base64 uses {@code java.util.Base64} (available since API 26, the
 * app's minSdk) so the class stays free of Android runtime stubs.
 *
 * <p>Two shapes:
 * <ul>
 *   <li>OpenAI-compatible: multipart {@code POST /audio/transcriptions}
 *       with {@code file}, {@code model} and {@code response_format=json};
 *       the reply is a JSON object with a {@code text} field.</li>
 *   <li>Gemini: {@code POST /models/<model>:generateContent} with the
 *       WAV carried as base64 {@code inline_data}; the reply text is the
 *       concatenation of {@code candidates[0].content.parts[*].text}.</li>
 * </ul>
 */
final class CloudAsrRequests {
    private CloudAsrRequests() {
    }

    static final MediaType WAV = MediaType.get("audio/wav");
    static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    /** Failure with a user-presentable, credential-free diagnostic. */
    static final class CloudAsrException extends Exception {
        CloudAsrException(String message) {
            super(message);
        }
    }

    /** Primary language subtag ("es-ES" → "es"), or null for auto/none. */
    static String languageOnly(String languageTag) {
        if (languageTag == null) return null;
        String tag = languageTag.trim();
        if (tag.isEmpty() || "auto".equalsIgnoreCase(tag)) return null;
        int dash = tag.indexOf('-');
        String primary = dash > 0 ? tag.substring(0, dash) : tag;
        return primary.isEmpty() ? null : primary.toLowerCase(java.util.Locale.ROOT);
    }

    // ------------------------------------------------------------ OpenAI

    static Request buildOpenAiTranscription(CloudAsrConfig config, byte[] wav) {
        MultipartBody.Builder body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "audio.wav", RequestBody.create(wav, WAV))
                .addFormDataPart("model", config.model)
                .addFormDataPart("response_format", "json");
        String language = languageOnly(config.languageTag);
        if (language != null) body.addFormDataPart("language", language);
        return new Request.Builder()
                .url(ProviderEndpoint.audioTranscriptions(config.baseUrl))
                .header("Authorization", "Bearer " + config.apiKey)
                .post(body.build())
                .build();
    }

    static String parseOpenAiTranscription(String responseBody) throws CloudAsrException {
        JSONObject root = parseJson(responseBody);
        String error = openAiErrorMessage(root);
        if (error != null) throw new CloudAsrException(error);
        String text = root.optString("text", "");
        if (text.trim().isEmpty()) {
            throw new CloudAsrException("provider returned no transcript text");
        }
        return text;
    }

    /** The provider's own error message, redacted, or null when absent. */
    static String openAiErrorMessage(JSONObject root) {
        if (root == null) return null;
        JSONObject error = root.optJSONObject("error");
        if (error == null) return null;
        String message = error.optString("message", "");
        return message.isEmpty() ? "provider returned an error" : CredentialRedaction.redact(message);
    }

    // ------------------------------------------------------------ Gemini

    static String geminiEndpoint(String baseUrl, String model) {
        String base = baseUrl != null ? baseUrl.trim() : "";
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + "/models/" + model + ":generateContent";
    }

    static String geminiInstruction(String languageTag) {
        String language = languageOnly(languageTag);
        if (language != null) {
            return "Transcribe this audio verbatim in the language with ISO code \""
                    + language + "\". Output only the transcript text, with no "
                    + "commentary, labels or quotation marks.";
        }
        return "Transcribe this audio verbatim, exactly as spoken. Output only "
                + "the transcript text, with no commentary, labels or quotation marks.";
    }

    static String buildGeminiBody(CloudAsrConfig config, byte[] wav) throws CloudAsrException {
        try {
            JSONObject part = new JSONObject()
                    .put("text", geminiInstruction(config.languageTag));
            JSONObject inline = new JSONObject()
                    .put("mime_type", "audio/wav")
                    .put("data", java.util.Base64.getEncoder().encodeToString(wav));
            JSONObject content = new JSONObject()
                    .put("parts", new JSONArray().put(part).put(new JSONObject().put("inline_data", inline)));
            return new JSONObject()
                    .put("contents", new JSONArray().put(content))
                    .toString();
        } catch (JSONException e) {
            throw new CloudAsrException("could not build the Gemini request");
        }
    }

    static Request buildGeminiTranscription(CloudAsrConfig config, byte[] wav)
            throws CloudAsrException {
        return new Request.Builder()
                .url(geminiEndpoint(config.baseUrl, config.model))
                .header("x-goog-api-key", config.apiKey)
                .post(RequestBody.create(buildGeminiBody(config, wav), JSON))
                .build();
    }

    static String parseGeminiTranscription(String responseBody) throws CloudAsrException {
        JSONObject root = parseJson(responseBody);
        JSONObject error = root.optJSONObject("error");
        if (error != null) {
            String message = error.optString("message", "");
            throw new CloudAsrException(message.isEmpty()
                    ? "provider returned an error" : CredentialRedaction.redact(message));
        }
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            throw new CloudAsrException("provider returned no transcript text");
        }
        JSONObject content = candidates.optJSONObject(0) != null
                ? candidates.optJSONObject(0).optJSONObject("content") : null;
        JSONArray parts = content != null ? content.optJSONArray("parts") : null;
        if (parts == null) throw new CloudAsrException("provider returned no transcript text");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part != null) text.append(part.optString("text", ""));
        }
        if (text.toString().trim().isEmpty()) {
            throw new CloudAsrException("provider returned no transcript text");
        }
        return text.toString();
    }

    // ------------------------------------------------------------ shared

    static JSONObject parseJson(String body) throws CloudAsrException {
        if (body == null || body.trim().isEmpty()) {
            throw new CloudAsrException("provider returned an empty response");
        }
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new CloudAsrException("provider returned an unreadable response");
        }
    }

    /** Builds the request for the config's provider shape. */
    static Request build(CloudAsrConfig config, byte[] wav) throws CloudAsrException {
        if (wav == null || wav.length == 0) {
            throw new CloudAsrException("no audio to transcribe");
        }
        if (wav.length > config.provider.maxAudioBytes) {
            throw new CloudAsrException("audio chunk exceeds the provider's size limit");
        }
        return config.provider.shape == CloudAsrProviders.Shape.GEMINI_GENERATE_CONTENT
                ? buildGeminiTranscription(config, wav)
                : buildOpenAiTranscription(config, wav);
    }
}
