package com.marodriguezd.auratranscribe

import java.io.IOException
import java.util.concurrent.TimeUnit

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Synchronous cloud transcription over OkHttp. Runs entirely on the
 * caller's background thread (the file-decode thread); the one in-flight
 * call can be cancelled through [cancelInFlight] when the
 * owning operation is invalidated.
 *
 * <p>Every failure — network, HTTP status, unparseable reply, empty
 * transcript — surfaces as a [CloudAsrRequests.CloudAsrException]
 * with a credential-free diagnostic, so the caller can fall back to the
 * on-device engine and tell the user it did.
 */
internal class CloudAsrClient {
    private val config: CloudAsrConfig
    private val client: OkHttpClient

    @Volatile
    private var inFlight: Call? = null

    constructor(config: CloudAsrConfig) : this(config, buildClient())

    constructor(config: CloudAsrConfig, client: OkHttpClient) {
        this.config = config
        this.client = client
    }

    fun cancelInFlight() {
        val call = inFlight
        call?.cancel()
    }

    /** Transcribes one WAV chunk; never returns an empty transcript. */
    @Throws(CloudAsrRequests.CloudAsrException::class)
    fun transcribe(wav: ByteArray?): String {
        if (!config.isConfigured()) {
            throw CloudAsrRequests.CloudAsrException("cloud transcription is not configured")
        }
        val request = CloudAsrRequests.build(config, wav)
        val call = client.newCall(request)
        inFlight = call
        try {
            call.execute().use { response ->
                val body = readBodyBounded(response)
                if (!response.isSuccessful) {
                    throw CloudAsrRequests.CloudAsrException(
                            HttpErrorText.format(response.code,
                                    HttpErrorText.withDetail(
                                            HttpErrorText.statusMessage(response.code),
                                            providerErrorDetail(body))))
                }
                return if (config.provider!!.shape
                        == CloudAsrProviders.Shape.GEMINI_GENERATE_CONTENT)
                    CloudAsrRequests.parseGeminiTranscription(body)
                else
                    CloudAsrRequests.parseOpenAiTranscription(body)
            }
        } catch (e: IOException) {
            throw CloudAsrRequests.CloudAsrException(
                    "cloud transcription request failed (" + e.javaClass.simpleName + ")")
        } finally {
            if (inFlight === call) inFlight = null
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 30
        private const val WRITE_TIMEOUT_SECONDS = 60
        private const val READ_TIMEOUT_SECONDS = 120
        private const val CALL_TIMEOUT_SECONDS = 180
        private const val MAX_RESPONSE_BODY_BYTES = 1024 * 1024

        @JvmStatic
        private fun buildClient(): OkHttpClient {
            return OkHttpClient.Builder()
                    .connectTimeout(CONNECT_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .writeTimeout(WRITE_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .readTimeout(READ_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .callTimeout(CALL_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .retryOnConnectionFailure(false)
                    .build()
        }

        @JvmStatic
        @Throws(IOException::class)
        private fun readBodyBounded(response: Response): String {
            val body = response.body ?: return ""
            if (body.contentLength() > MAX_RESPONSE_BODY_BYTES) {
                throw IOException("provider response too large")
            }
            // The bound applies while reading, not after (tanda C
            // M19): with an unknown or lying length, body.string()
            // would load the whole response into memory before any
            // truncation could happen. Read at most one byte past
            // the limit; more than that is the same "too large"
            // failure the honest-length path already throws.
            val bytes = body.byteStream().use { stream ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(chunk, 0, minOf(chunk.size, MAX_RESPONSE_BODY_BYTES + 1 - total))
                    if (read < 0) break
                    total += read
                    if (total > MAX_RESPONSE_BODY_BYTES) {
                        throw IOException("provider response too large")
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        }

        /** Best-effort provider error detail for the diagnostic, redacted. */
        @JvmStatic
        private fun providerErrorDetail(body: String?): String {
            if (body == null || body.trim().isEmpty()) return ""
            try {
                val root = org.json.JSONObject(body)
                val openAi = CloudAsrRequests.openAiErrorMessage(root)
                if (openAi != null) return openAi
                val error = root.optJSONObject("error")
                if (error != null) {
                    return CredentialRedaction.redact(error.optString("message", ""))
                }
            } catch (ignored: org.json.JSONException) {
            }
            return ""
        }
    }
}
