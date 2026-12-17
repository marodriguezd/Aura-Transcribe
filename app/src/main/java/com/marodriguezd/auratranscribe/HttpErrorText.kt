package com.marodriguezd.auratranscribe

/** What a provider's HTTP status means for the user. */
object HttpErrorText {

    @JvmStatic
    fun statusMessage(code: Int): String =
        when (code) {
            400 -> "bad request (check the model and provider)"
            401 -> "unauthorized (check the API key)"
            403 -> "forbidden (check the API key or account)"
            404 -> "endpoint or model not found"
            408 -> "provider timed out"
            429 -> "provider rate limit or quota exceeded"
            else -> "provider rejected the request"
        }

    @JvmStatic
    fun withDetail(message: String?, detail: String?): String? {
        if (detail.isNullOrEmpty()) return message
        return "$message: $detail"
    }

    @JvmStatic
    fun format(code: Int, message: String?): String = "API Error $code: $message"
}
