package com.marodriguezd.auratranscribe;

import android.util.Log;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

/**
 * Production {@link OnDeviceSubtitleTranslator.Backend} over Google's
 * ML Kit Translate SDK (proprietary Google SDK, restored by Miguel's
 * decision of 2026-12-13; its terms are inventoried in
 * THIRD_PARTY_NOTICES.md §4). Language packs download through Google
 * Play Services on first use; translation then runs fully on-device.
 * On devices without Play Services the probe fails and every request
 * reports unavailability, so subtitles stay in the original language.
 */
final class MlKitTranslationBackend implements OnDeviceSubtitleTranslator.Backend {
    private static final String TAG = "MlKitTranslationBackend";

    private Boolean mAvailable;

    @Override
    public synchronized boolean isAvailable() {
        if (mAvailable != null) return mAvailable;
        boolean ok = false;
        try {
            TranslatorOptions probeOpts = new TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.SPANISH)
                    .build();
            Translator probeClient = Translation.getClient(probeOpts);
            try {
                probeClient.close();
            } catch (Throwable ignored) {
            }
            ok = true;
        } catch (Throwable t) {
            Log.w(TAG, "ML Kit translation unavailable on this device; "
                    + "subtitles stay in the original language", t);
        }
        mAvailable = ok;
        return ok;
    }

    @Override
    public Client createClient(String sourceCode, String targetCode) {
        String srcConst = languageConstant(sourceCode);
        String tgtConst = languageConstant(targetCode);
        if (srcConst == null || tgtConst == null) return null;
        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(srcConst)
                .setTargetLanguage(tgtConst)
                .build();
        return new MlKitClient(Translation.getClient(options));
    }

    /** App language code → ML Kit {@link TranslateLanguage} constant. */
    static String languageConstant(String code) {
        if (code == null) return null;
        switch (code) {
            case "en": return TranslateLanguage.ENGLISH;
            case "es": return TranslateLanguage.SPANISH;
            case "fr": return TranslateLanguage.FRENCH;
            case "de": return TranslateLanguage.GERMAN;
            case "it": return TranslateLanguage.ITALIAN;
            case "pt": return TranslateLanguage.PORTUGUESE;
            case "ru": return TranslateLanguage.RUSSIAN;
            case "zh": return TranslateLanguage.CHINESE;
            case "ja": return TranslateLanguage.JAPANESE;
            case "ko": return TranslateLanguage.KOREAN;
            default: return null;
        }
    }

    private static final class MlKitClient implements Client {
        private final Translator mTranslator;

        MlKitClient(Translator translator) {
            mTranslator = translator;
        }

        @Override
        public void downloadModel(ResultCallback callback) {
            mTranslator.downloadModelIfNeeded()
                    .addOnSuccessListener(v -> callback.onResult(true, null))
                    .addOnFailureListener(e -> callback.onResult(false, e));
        }

        @Override
        public void translate(String text, TextCallback callback) {
            mTranslator.translate(text)
                    .addOnSuccessListener(translated -> callback.onResult(translated, null))
                    .addOnFailureListener(e -> callback.onResult(null, e));
        }

        @Override
        public void close() {
            mTranslator.close();
        }
    }
}
