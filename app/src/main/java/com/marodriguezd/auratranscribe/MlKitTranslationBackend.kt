package com.marodriguezd.auratranscribe

import android.os.SystemClock
import android.util.Log
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Production [OnDeviceSubtitleTranslator.Backend] over Google's
 * ML Kit Translate SDK (proprietary Google SDK, restored by Miguel's
 * decision of 2026-12-13; its terms are inventoried in
 * THIRD_PARTY_NOTICES.md §4). Language packs download through Google
 * Play Services on first use; translation then runs fully on-device.
 * On devices without Play Services the probe fails and every request
 * reports unavailability, so subtitles stay in the original language.
 */
internal class MlKitTranslationBackend : OnDeviceSubtitleTranslator.Backend {

    private var mAvailable: Boolean? = null
    private var mUnavailableSinceMs = 0L

    @Synchronized
    override fun isAvailable(): Boolean {
        val cached = mAvailable
        // A positive answer is cached for the process; a negative
        // one expires (B23): the first probe used to be able to
        // catch a transient Play Services state and disable
        // translation until the app restarted.
        if (cached != null && (cached ||
                SystemClock.elapsedRealtime() - mUnavailableSinceMs < UNAVAILABLE_RETRY_MS)
        ) {
            return cached
        }
        var ok = false
        try {
            val probeOpts = TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.SPANISH)
                .build()
            val probeClient = Translation.getClient(probeOpts)
            try {
                probeClient.close()
            } catch (ignored: Throwable) {
            }
            ok = true
        } catch (t: Throwable) {
            Log.w(
                TAG, "ML Kit translation unavailable on this device; " +
                    "subtitles stay in the original language", t
            )
        }
        mAvailable = ok
        if (!ok) mUnavailableSinceMs = SystemClock.elapsedRealtime()
        return ok
    }

    override fun createClient(
        sourceCode: String,
        targetCode: String
    ): OnDeviceSubtitleTranslator.Backend.Client? {
        val srcConst = languageConstant(sourceCode) ?: return null
        val tgtConst = languageConstant(targetCode) ?: return null
        val opts = TranslatorOptions.Builder()
            .setSourceLanguage(srcConst)
            .setTargetLanguage(tgtConst)
            .build()
        return MlKitClient(Translation.getClient(opts))
    }

    private class MlKitClient(
        private val mTranslator: Translator
    ) : OnDeviceSubtitleTranslator.Backend.Client {

        override fun downloadModel(
            callback: OnDeviceSubtitleTranslator.Backend.ResultCallback
        ) {
            mTranslator.downloadModelIfNeeded()
                .addOnSuccessListener { callback.onResult(true, null) }
                .addOnFailureListener { e -> callback.onResult(false, e) }
        }

        override fun translate(
            text: String,
            callback: OnDeviceSubtitleTranslator.Backend.TextCallback
        ) {
            mTranslator.translate(text)
                .addOnSuccessListener { translated -> callback.onResult(translated, null) }
                .addOnFailureListener { e -> callback.onResult(null, e) }
        }

        override fun close() {
            mTranslator.close()
        }
    }

    companion object {
        private const val UNAVAILABLE_RETRY_MS = 60000L
        private const val TAG = "MlKitTranslationBackend"

        /** App language code → ML Kit [TranslateLanguage] constant. */
        internal fun languageConstant(code: String?): String? {
            if (code == null) return null
            return when (code) {
                "en" -> TranslateLanguage.ENGLISH
                "es" -> TranslateLanguage.SPANISH
                "fr" -> TranslateLanguage.FRENCH
                "de" -> TranslateLanguage.GERMAN
                "it" -> TranslateLanguage.ITALIAN
                "pt" -> TranslateLanguage.PORTUGUESE
                "ru" -> TranslateLanguage.RUSSIAN
                "zh" -> TranslateLanguage.CHINESE
                "ja" -> TranslateLanguage.JAPANESE
                "ko" -> TranslateLanguage.KOREAN
                else -> null
            }
        }
    }
}
