package com.marodriguezd.auratranscribe;

public interface SubtitleTranslator {
    void translate(String sourceText, String sourceLanguage, String targetLanguage,
                   Callback callback);

    void cancelAll();

    interface Callback {
        void onSuccess(String translatedText);

        void onFailure(Throwable error);

        default void onUnavailable() {
        }
    }
}
