package com.marodriguezd.auratranscribe;

import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * On-device subtitle translation engine: Google ML Kit Translate behind
 * the {@link SubtitleTranslator} contract (restored by Miguel's decision
 * of 2026-12-13, which superseded the engine's removal in the GPL-3.0
 * relicense; the application's own code stays GPL-3.0-only and ML Kit
 * remains a proprietary Google SDK — see THIRD_PARTY_NOTICES.md §4).
 *
 * <p>Language packs are downloaded per language pair on first use
 * (through Google Play Services); translation itself then runs fully
 * on-device and offline. While a pack is downloading — or when the
 * engine is unavailable or a pair has failed — every request reports
 * unavailability and {@code LiveSubtitleService} keeps showing the
 * original-language subtitles: translation never blocks the caption
 * pipeline.
 *
 * <p>The pair bookkeeping (downloaded / downloading / failed sets and
 * the session generation) lives in this class against the {@link
 * Backend} seam, so the whole flow is JVM-testable with a fake backend;
 * {@link MlKitTranslationBackend} is the production ML Kit wiring.
 */
public final class OnDeviceSubtitleTranslator implements SubtitleTranslator {
    private static final String TAG = "OnDeviceSubtitleTranslator";

    /** Language codes the engine can serve (sources and targets the
     * subtitle screens can produce: {@link SubtitleTranslationTargets}). */
    private static final Set<String> SUPPORTED_CODES = new HashSet<>();
    static {
        SUPPORTED_CODES.add("en");
        SUPPORTED_CODES.add("es");
        SUPPORTED_CODES.add("fr");
        SUPPORTED_CODES.add("de");
        SUPPORTED_CODES.add("it");
        SUPPORTED_CODES.add("pt");
        SUPPORTED_CODES.add("ru");
        SUPPORTED_CODES.add("zh");
        SUPPORTED_CODES.add("ja");
        SUPPORTED_CODES.add("ko");
    }

    /** One language pair's download state, for visible status surfaces. */
    public enum PairState { UNKNOWN, DOWNLOADING, READY, FAILED, UNAVAILABLE }

    /**
     * The engine operations the bookkeeping needs, abstracted so tests
     * can drive the flow without the ML Kit SDK. All callbacks may fire
     * on any thread; implementations must eventually invoke exactly one
     * of them per call.
     */
    public interface Backend {
        /** Whether the translation stack exists on this device at all. */
        boolean isAvailable();

        /**
         * Creates the client for a pair, or {@code null} when the pair
         * cannot be served. May throw when the stack is broken; the
         * caller treats that as a failed pair.
         */
        Client createClient(String sourceCode, String targetCode) throws Exception;

        interface Client {
            /** Downloads the pair's language pack if it is not on device yet. */
            void downloadModel(ResultCallback callback);

            /** Translates {@code text} with the already-created pair client. */
            void translate(String text, TextCallback callback);

            void close();
        }

        interface ResultCallback {
            void onResult(boolean success, Throwable error);
        }

        interface TextCallback {
            void onResult(String translatedText, Throwable error);
        }
    }

    /** Callers waiting on one pair's in-flight pack download. */
    private static final class DownloadWaiters {
        final List<Runnable> ready = new ArrayList<>();
        final List<DownloadFailure> failures = new ArrayList<>();
    }

    private final Backend mBackend;
    private final Map<String, Backend.Client> mClients = new HashMap<>();
    private final Set<String> mDownloaded = new HashSet<>();
    private final Set<String> mDownloading = new HashSet<>();
    private final Set<String> mFailed = new HashSet<>();
    private final Map<String, DownloadWaiters> mPendingDownloads = new HashMap<>();
    private int mGeneration = 0;

    public OnDeviceSubtitleTranslator() {
        this(new MlKitTranslationBackend());
    }

    /** Test seam: drive the bookkeeping with a fake backend. */
    OnDeviceSubtitleTranslator(Backend backend) {
        mBackend = backend;
    }

    static boolean isSupportedCode(String code) {
        return code != null && SUPPORTED_CODES.contains(code);
    }

    private static String pairKey(String sourceCode, String targetCode) {
        return sourceCode + ":" + targetCode;
    }

    /** The pair's current download state, for status display. */
    public synchronized PairState pairState(String sourceCode, String targetCode) {
        if (sourceCode == null || targetCode == null
                || sourceCode.equals(targetCode)) {
            return PairState.READY;
        }
        if (!isSupportedCode(sourceCode) || !isSupportedCode(targetCode)) {
            return PairState.UNAVAILABLE;
        }
        if (!mBackend.isAvailable()) return PairState.UNAVAILABLE;
        String key = pairKey(sourceCode, targetCode);
        if (mFailed.contains(key)) return PairState.FAILED;
        if (mDownloaded.contains(key)) return PairState.READY;
        if (mDownloading.contains(key)) return PairState.DOWNLOADING;
        return PairState.UNKNOWN;
    }

    private synchronized boolean isCurrentGeneration(int reqGen) {
        return reqGen == mGeneration;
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
        if (!mBackend.isAvailable()) {
            callback.onUnavailable();
            callback.onFailure(new IllegalStateException("ML Kit translation unavailable"));
            return;
        }

        final int reqGen;
        synchronized (this) {
            reqGen = mGeneration;
        }
        final String key = pairKey(sourceLanguage, targetLanguage);
        final Backend.Client client = getOrCreateClient(key, sourceLanguage, targetLanguage,
                callback);
        if (client == null) return;

        final boolean packDownloaded;
        synchronized (this) {
            packDownloaded = mDownloaded.contains(key);
        }
        if (packDownloaded) {
            runTranslate(client, key, sourceText, reqGen, callback);
        } else {
            startDownload(client, key, reqGen,
                    () -> runTranslate(client, key, sourceText, reqGen, callback),
                    error -> {
                        callback.onUnavailable();
                        callback.onFailure(error != null ? error : new IllegalStateException(
                                "Download failed for " + key));
                    });
        }
    }

    private Backend.Client getOrCreateClient(String key, String sourceCode, String targetCode,
                                             Callback callback) {
        synchronized (this) {
            if (mFailed.contains(key)) {
                if (callback != null) {
                    callback.onUnavailable();
                    callback.onFailure(new IllegalStateException("Translator failed for " + key));
                }
                return null;
            }
            Backend.Client existing = mClients.get(key);
            if (existing != null) return existing;

            if (!isSupportedCode(sourceCode) || !isSupportedCode(targetCode)) {
                if (callback != null) {
                    callback.onUnavailable();
                    callback.onFailure(
                            new IllegalArgumentException("Unsupported language pair: " + key));
                }
                return null;
            }
            try {
                Backend.Client created = mBackend.createClient(sourceCode, targetCode);
                if (created == null) {
                    mFailed.add(key);
                    if (callback != null) {
                        callback.onUnavailable();
                        callback.onFailure(new IllegalStateException(
                                "No translator client for " + key));
                    }
                    return null;
                }
                mClients.put(key, created);
                return created;
            } catch (Throwable t) {
                Log.w(TAG, "Failed to create translator for " + key + "; showing original", t);
                mFailed.add(key);
                if (callback != null) {
                    callback.onUnavailable();
                    callback.onFailure(t);
                }
                return null;
            }
        }
    }

    private interface DownloadFailure {
        void onDownloadFailed(Throwable error);
    }

    /**
     * Runs the pair's pack download, deduplicated per pair: when a
     * download for {@code key} is already in flight, the caller joins
     * its waiter list instead of launching a second
     * {@code downloadModel} on the same client, and every waiter is
     * served by that one download — {@code onReady} on success,
     * {@code onFailure} (when non-null) on failure, which also marks
     * the pair failed for the rest of the session.
     */
    private void startDownload(Backend.Client client, String key, int reqGen,
                               Runnable onReady, DownloadFailure onFailure) {
        final DownloadWaiters waiters;
        synchronized (this) {
            DownloadWaiters pending = mPendingDownloads.get(key);
            if (pending != null) {
                if (onReady != null) pending.ready.add(onReady);
                if (onFailure != null) pending.failures.add(onFailure);
                return;
            }
            waiters = new DownloadWaiters();
            if (onReady != null) waiters.ready.add(onReady);
            if (onFailure != null) waiters.failures.add(onFailure);
            mPendingDownloads.put(key, waiters);
            mDownloading.add(key);
        }
        client.downloadModel((success, error) -> {
            synchronized (this) {
                // A stale completion (the pair was cancelled and a new
                // download started since) must not touch the new
                // download's bookkeeping or serve its waiters.
                if (mPendingDownloads.get(key) != waiters) return;
                mPendingDownloads.remove(key);
                mDownloading.remove(key);
                if (reqGen != mGeneration) return;
                if (success) {
                    mDownloaded.add(key);
                    mFailed.remove(key);
                } else {
                    mFailed.add(key);
                }
            }
            if (reqGen != mGeneration) return;
            if (success) {
                for (Runnable ready : waiters.ready) ready.run();
            } else {
                Log.w(TAG, "Language pack download failed for " + key + "; showing original",
                        error);
                for (DownloadFailure failure : waiters.failures) {
                    failure.onDownloadFailed(error);
                }
            }
        });
    }

    private void runTranslate(Backend.Client client, String key, String sourceText, int reqGen,
                              Callback callback) {
        client.translate(sourceText, (translated, error) -> {
            if (!isCurrentGeneration(reqGen)) return;
            if (error == null && translated != null) {
                callback.onSuccess(translated);
            } else {
                Log.w(TAG, "Translation failed for " + key + "; showing original", error);
                callback.onUnavailable();
                callback.onFailure(error != null ? error
                        : new IllegalStateException("Translation failed for " + key));
            }
        });
    }

    /**
     * Downloads the pair's language pack ahead of a session so the
     * first live captions are already translated. Reports the visible
     * states through {@code cb}: downloading, then ready or
     * unavailable.
     */
    public void prewarm(String sourceLanguage, String targetLanguage, PrewarmCallback cb) {
        if (sourceLanguage == null || targetLanguage == null
                || sourceLanguage.equals(targetLanguage)) {
            if (cb != null) cb.onReady();
            return;
        }
        if (!mBackend.isAvailable()) {
            if (cb != null) cb.onUnavailable();
            return;
        }
        final int reqGen;
        synchronized (this) {
            reqGen = mGeneration;
        }
        final String key = pairKey(sourceLanguage, targetLanguage);
        final Backend.Client client = getOrCreateClient(key, sourceLanguage, targetLanguage,
                null);
        if (client == null) {
            if (cb != null) cb.onUnavailable();
            return;
        }
        synchronized (this) {
            if (mDownloaded.contains(key)) {
                if (cb != null) cb.onReady();
                return;
            }
        }
        if (cb != null) cb.onDownloading();
        startDownload(client, key, reqGen, () -> {
            if (cb != null) cb.onReady();
        }, error -> {
            if (cb != null) cb.onUnavailable();
        });
    }

    public interface PrewarmCallback {
        void onReady();

        default void onUnavailable() { }

        default void onDownloading() { }
    }

    @Override
    public void cancelAll() {
        synchronized (this) {
            mGeneration++;
            for (Backend.Client client : mClients.values()) {
                try {
                    client.close();
                } catch (Throwable ignored) {
                }
            }
            mClients.clear();
            mDownloaded.clear();
            mDownloading.clear();
            mPendingDownloads.clear();
            mFailed.clear();
        }
    }
}
