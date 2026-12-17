package com.marodriguezd.auratranscribe

interface SubtitleTranslator {
    fun translate(
        sourceText: String?,
        sourceLanguage: String?,
        targetLanguage: String?,
        callback: Callback
    )

    fun cancelAll()

    interface Callback {
        fun onSuccess(translatedText: String?)

        fun onFailure(error: Throwable)

        fun onUnavailable() {
        }
    }
}
