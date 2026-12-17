package com.marodriguezd.auratranscribe

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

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
internal object CloudAsrRequests {
    @JvmField
    val WAV: MediaType = "audio/wav".toMediaType()

    @JvmField
    val JSON: MediaType = "application/json; charset=utf-8".toMediaType()

    /** Failure with a user-presentable, credential-free diagnostic. */
    class CloudAsrException(message: String?) : Exception(message)

    /** Primary language subtag ("es-ES" → "es"), or null for auto/none. */
    @JvmStatic
    fun languageOnly(languageTag: String?): String? {
        if (languageTag == null) return null
        val tag = languageTag.trim()
        if (tag.isEmpty() || "auto".equals(tag, ignoreCase = true)) return null
        val dash = tag.indexOf('-')
        val primary = if (dash > 0) tag.substring(0, dash) else tag
        return if (primary.isEmpty()) null else primary.lowercase(java.util.Locale.ROOT)
    }

    // ------------------------------------------------------------ OpenAI

    @JvmStatic
    fun buildOpenAiTranscription(config: CloudAsrConfig, wav: ByteArray): Request {
        val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "audio.wav", wav.toRequestBody(WAV))
                .addFormDataPart("model", config.model)
                .addFormDataPart("response_format", "json")
        val language = languageOnly(config.languageTag)
        if (language != null) body.addFormDataPart("language", language)
        return Request.Builder()
                .url(ProviderEndpoint.audioTranscriptions(config.baseUrl))
                .header("Authorization", "Bearer " + config.apiKey)
                .post(body.build())
                .build()
    }

    @JvmStatic
    @Throws(CloudAsrException::class)
    fun parseOpenAiTranscription(responseBody: String?): String {
        val root = parseJson(responseBody)
        val error = openAiErrorMessage(root)
        if (error != null) throw CloudAsrException(error)
        val text = root.optString("text", "")
        if (text.trim().isEmpty()) {
            throw CloudAsrException("provider returned no transcript text")
        }
        return text
    }

    /** The provider's own error message, redacted, or null when absent. */
    @JvmStatic
    fun openAiErrorMessage(root: JSONObject?): String? {
        if (root == null) return null
        val error = root.optJSONObject("error") ?: return null
        val message = error.optString("message", "")
        return if (message.isEmpty()) "provider returned an error"
        else CredentialRedaction.redact(message)
    }

    // ------------------------------------------------------------ Gemini

    @JvmStatic
    fun geminiEndpoint(baseUrl: String?, model: String?): String {
        var base = if (baseUrl != null) baseUrl.trim() else ""
        while (base.endsWith("/")) base = base.substring(0, base.length - 1)
        return base + "/models/" + model + ":generateContent"
    }

    @JvmStatic
    fun geminiInstruction(languageTag: String?): String {
        val language = languageOnly(languageTag)
        if (language != null) {
            return "Transcribe this audio verbatim in the language with ISO code \"" +
                    language + "\". Output only the transcript text, with no " +
                    "commentary, labels or quotation marks."
        }
        return "Transcribe this audio verbatim, exactly as spoken. Output only " +
                "the transcript text, with no commentary, labels or quotation marks."
    }

    @JvmStatic
    @Throws(CloudAsrException::class)
    fun buildGeminiBody(config: CloudAsrConfig, wav: ByteArray): String {
        try {
            val part = JSONObject()
                    .put("text", geminiInstruction(config.languageTag))
            val inline = JSONObject()
                    .put("mime_type", "audio/wav")
                    .put("data", java.util.Base64.getEncoder().encodeToString(wav))
            val content = JSONObject()
                    .put("parts", JSONArray().put(part)
                            .put(JSONObject().put("inline_data", inline)))
            return JSONObject()
                    .put("contents", JSONArray().put(content))
                    .toString()
        } catch (e: JSONException) {
            throw CloudAsrException("could not build the Gemini request")
        }
    }

    @JvmStatic
    @Throws(CloudAsrException::class)
    fun buildGeminiTranscription(config: CloudAsrConfig, wav: ByteArray): Request {
        return Request.Builder()
                .url(geminiEndpoint(config.baseUrl, config.model))
                .header("x-goog-api-key", config.apiKey)
                .post(buildGeminiBody(config, wav).toRequestBody(JSON))
                .build()
    }

    @JvmStatic
    @Throws(CloudAsrException::class)
    fun parseGeminiTranscription(responseBody: String?): String {
        val root = parseJson(responseBody)
        val error = root.optJSONObject("error")
        if (error != null) {
            val message = error.optString("message", "")
            throw CloudAsrException(if (message.isEmpty())
                "provider returned an error" else CredentialRedaction.redact(message))
        }
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            throw CloudAsrException("provider returned no transcript text")
        }
        val first = candidates.optJSONObject(0)
        val content = if (first != null) first.optJSONObject("content") else null
        val parts = content?.optJSONArray("parts")
        if (parts == null) throw CloudAsrException("provider returned no transcript text")
        val text = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i)
            if (part != null) text.append(part.optString("text", ""))
        }
        if (text.toString().trim().isEmpty()) {
            throw CloudAsrException("provider returned no transcript text")
        }
        return text.toString()
    }

    // ------------------------------------------------------------ shared

    @JvmStatic
    @Throws(CloudAsrException::class)
    fun parseJson(body: String?): JSONObject {
        if (body == null || body.trim().isEmpty()) {
            throw CloudAsrException("provider returned an empty response")
        }
        try {
            return JSONObject(body)
        } catch (e: JSONException) {
            throw CloudAsrException("provider returned an unreadable response")
        }
    }

    /** Builds the request for the config's provider shape. */
    @JvmStatic
    @Throws(CloudAsrException::class)
    fun build(config: CloudAsrConfig, wav: ByteArray?): Request {
        if (wav == null || wav.isEmpty()) {
            throw CloudAsrException("no audio to transcribe")
        }
        if (wav.size.toLong() > config.provider!!.maxAudioBytes) {
            throw CloudAsrException("audio chunk exceeds the provider's size limit")
        }
        return if (config.provider!!.shape == CloudAsrProviders.Shape.GEMINI_GENERATE_CONTENT)
            buildGeminiTranscription(config, wav)
        else
            buildOpenAiTranscription(config, wav)
    }
}
