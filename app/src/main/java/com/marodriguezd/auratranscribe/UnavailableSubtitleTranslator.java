package com.marodriguezd.auratranscribe;

/**
 * Subtitle translator placeholder since the proprietary ML Kit engine was
 * removed for the GPL-3.0 relicense: there is currently no free on-device
 * translation engine in the build, so every request reports
 * unavailability and {@code LiveSubtitleService} falls back to the
 * original-language subtitles with its one-time notice — the same
 * degradation the ML Kit path used on devices without Play Services.
 * A free engine (Bergamot / Firefox Translations, MPL-2.0) is planned
 * behind this same {@link SubtitleTranslator} interface.
 */
public final class UnavailableSubtitleTranslator implements SubtitleTranslator {
    @Override
    public void translate(String sourceText, String sourceLanguage, String targetLanguage,
                          Callback callback) {
        if (callback != null) callback.onUnavailable();
    }

    @Override
    public void cancelAll() {
    }
}
