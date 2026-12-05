package dev.notune.transcribe;

import android.util.Log;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class OnDeviceSubtitleTranslator implements SubtitleTranslator {
    private static final String TAG = "OnDeviceSubtitleTranslator";

    private final Map<String, Translator> translators = new HashMap<>();
    private final Set<String> downloaded = new HashSet<>();
    private final Set<String> failed = new HashSet<>();
    private int generation = 0;
    private boolean availabilityChecked = false;
    private boolean available = false;

    private static String languageConstant(String code) {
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

    private synchronized boolean isAvailable() {
        if (availabilityChecked) return available;
        availabilityChecked = true;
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
            available = true;
        } catch (Throwable t) {
            Log.w(TAG, "ML Kit translation unavailable on this device; "
                    + "subtitles stay in the original language", t);
        }
        return available;
    }

    private synchronized boolean isCurrentGeneration(int reqGen) {
        return reqGen == generation;
    }

    @Override
    public void translate(String sourceText, String sourceLanguage, String targetLanguage,
                          Callback callback) {
        if (sourceText == null || sourceText.isEmpty()) {
            callback.onSuccess(sourceText);
            return;
        }
        if (sourceLanguage == null || targetLanguage == null
                || sourceLanguage.equals(targetLanguage)) {
            callback.onSuccess(sourceText);
            return;
        }
        if (!isAvailable()) {
            callback.onUnavailable();
            callback.onFailure(new IllegalStateException("ML Kit translation unavailable"));
            return;
        }

        final int reqGen;
        synchronized (this) {
            reqGen = generation;
        }
        final String key = sourceLanguage + ":" + targetLanguage;
        final Translator translator = getOrCreateTranslator(key, callback);
        if (translator == null) {
            return;
        }

        final boolean packDownloaded;
        synchronized (this) {
            packDownloaded = downloaded.contains(key);
        }
        if (packDownloaded) {
            runTranslate(translator, key, sourceText, reqGen, callback);
        } else {
            translator.downloadModelIfNeeded()
                    .addOnSuccessListener(v -> {
                        synchronized (this) {
                            if (reqGen != generation) return;
                            downloaded.add(key);
                            failed.remove(key);
                        }
                        runTranslate(translator, key, sourceText, reqGen, callback);
                    })
                    .addOnFailureListener(e -> {
                        synchronized (this) {
                            if (reqGen != generation) return;
                            failed.add(key);
                        }
                        Log.w(TAG, "Language pack download failed for " + key
                                + "; showing original", e);
                        callback.onUnavailable();
                        callback.onFailure(e);
                    });
        }
    }

    private Translator getOrCreateTranslator(String key, Callback callback) {
        synchronized (this) {
            if (failed.contains(key)) {
                if (callback != null) {
                    callback.onUnavailable();
                    callback.onFailure(new IllegalStateException("Translator failed for " + key));
                }
                return null;
            }
            Translator existing = translators.get(key);
            if (existing != null) return existing;

            try {
                String srcConst = languageConstant(key.substring(0, key.indexOf(':')));
                String tgtConst = languageConstant(key.substring(key.indexOf(':') + 1));
                if (srcConst == null || tgtConst == null) {
                    if (callback != null) {
                        callback.onUnavailable();
                        callback.onFailure(
                                new IllegalArgumentException("Unsupported language pair: " + key));
                    }
                    return null;
                }
                TranslatorOptions options = new TranslatorOptions.Builder()
                        .setSourceLanguage(srcConst)
                        .setTargetLanguage(tgtConst)
                        .build();
                Translator created = Translation.getClient(options);
                translators.put(key, created);
                return created;
            } catch (Throwable t) {
                Log.w(TAG, "Failed to create translator for " + key + "; showing original", t);
                failed.add(key);
                if (callback != null) {
                    callback.onUnavailable();
                    callback.onFailure(t);
                }
                return null;
            }
        }
    }

    private void runTranslate(Translator translator, String key, String sourceText, int reqGen,
                              Callback callback) {
        translator.translate(sourceText)
                .addOnSuccessListener(translated -> {
                    if (!isCurrentGeneration(reqGen)) return;
                    callback.onSuccess(translated);
                })
                .addOnFailureListener(e -> {
                    if (!isCurrentGeneration(reqGen)) return;
                    Log.w(TAG, "Translation failed for " + key + "; showing original", e);
                    callback.onUnavailable();
                    callback.onFailure(e);
                });
    }

    public void prewarm(String sourceLanguage, String targetLanguage,
                        PrewarmCallback cb) {
        if (sourceLanguage == null || targetLanguage == null
                || sourceLanguage.equals(targetLanguage)) {
            if (cb != null) cb.onReady();
            return;
        }
        if (!isAvailable()) {
            if (cb != null) cb.onUnavailable();
            return;
        }
        final int reqGen;
        synchronized (this) {
            reqGen = generation;
        }
        final String key = sourceLanguage + ":" + targetLanguage;
        final Translator translator = getOrCreateTranslator(key, null);
        if (translator == null) {
            if (cb != null) cb.onUnavailable();
            return;
        }
        synchronized (this) {
            if (downloaded.contains(key)) {
                if (cb != null) cb.onReady();
                return;
            }
        }
        translator.downloadModelIfNeeded()
                .addOnSuccessListener(v -> {
                    synchronized (this) {
                        if (reqGen != generation) return;
                        downloaded.add(key);
                        failed.remove(key);
                    }
                    if (cb != null) cb.onReady();
                })
                .addOnFailureListener(e -> {
                    synchronized (this) {
                        if (reqGen != generation) return;
                        failed.add(key);
                    }
                    if (cb != null) cb.onUnavailable();
                });
    }

    public interface PrewarmCallback {
        void onReady();
        default void onUnavailable() { }
    }

    @Override
    public void cancelAll() {
        synchronized (this) {
            generation++;
            for (Translator t : translators.values()) {
                try {
                    t.close();
                } catch (Throwable ignored) {
                }
            }
            translators.clear();
            downloaded.clear();
            failed.clear();
        }
    }
}
