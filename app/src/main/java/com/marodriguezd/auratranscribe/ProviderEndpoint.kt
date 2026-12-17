package com.marodriguezd.auratranscribe

/**
 * Turns a configured provider base URL into one concrete endpoint path.
 * Surrounding whitespace and trailing slashes never reach the request builder.
 */
object ProviderEndpoint {

    private const val CHAT_COMPLETIONS = "/chat/completions"
    private const val MODELS = "/models"
    private const val AUDIO_TRANSCRIPTIONS = "/audio/transcriptions"

    @JvmStatic
    fun chatCompletions(configuredUrl: String?): String = resolve(configuredUrl, CHAT_COMPLETIONS)

    @JvmStatic
    fun models(configuredUrl: String?): String = resolve(configuredUrl, MODELS)

    @JvmStatic
    fun audioTranscriptions(configuredUrl: String?): String =
        resolve(configuredUrl, AUDIO_TRANSCRIPTIONS)

    private fun resolve(configuredUrl: String?, path: String): String {
        var base = configuredUrl?.trim() ?: ""
        while (base.endsWith("/")) base = base.substring(0, base.length - 1)
        return if (base.endsWith(path)) base else base + path
    }
}
