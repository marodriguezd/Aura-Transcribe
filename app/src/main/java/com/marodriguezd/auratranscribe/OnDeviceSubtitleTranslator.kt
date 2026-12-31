package com.marodriguezd.auratranscribe

import android.util.Log
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

/**
 * On-device subtitle translation engine: Google ML Kit Translate behind
 * the [SubtitleTranslator] contract (restored by Miguel's decision
 * of 2026-12-13, which superseded the engine's removal in the GPL-3.0
 * relicense; the application's own code stays GPL-3.0-only and ML Kit
 * remains a proprietary Google SDK — see THIRD_PARTY_NOTICES.md §4).
 *
 * Language packs are downloaded per language pair on first use
 * (through Google Play Services); translation itself then runs fully
 * on-device and offline. While a pack is downloading — or when the
 * engine is unavailable or a pair has failed — every request reports
 * unavailability; the subtitle service holds the affected sentences
 * back and retires them unpublished rather than ever showing the
 * original-language text in place of a translation.
 *
 * The pair bookkeeping (downloaded / downloading / failed sets and
 * the session generation) lives in this class against the [Backend]
 * seam, so the whole flow is JVM-testable with a fake backend;
 * [MlKitTranslationBackend] is the production ML Kit wiring.
 *
 * A pair the engine declares unservable is bridged through English
 * (Pieza 6a; grill T5) under [SubtitlePivotPolicy]: the direct
 * attempt's declared failure reroutes the same request through the
 * two bridge legs, and a pair already latched failed goes straight
 * to them. The bridge is never silent — the registered
 * [PivotListener] hears about every bridged request — and a
 * declared failure of either leg is the request's declared failure,
 * exactly as a direct failure is.
 */
class OnDeviceSubtitleTranslator internal constructor(
    private val mBackend: Backend
) : SubtitleTranslator {

    constructor() : this(MlKitTranslationBackend())

    /** One language pair's download state, for visible status surfaces. */
    enum class PairState {
        UNKNOWN,
        DOWNLOADING,
        READY,
        FAILED,
        UNAVAILABLE
    }

    /**
     * The engine operations the bookkeeping needs, abstracted so tests
     * can drive the flow without the ML Kit SDK. All callbacks may fire
     * on any thread; implementations must eventually invoke exactly one
     * of them per call.
     */
    interface Backend {
        /** Whether the translation stack exists on this device at all. */
        fun isAvailable(): Boolean

        /**
         * Creates the client for a pair, or `null` when the pair
         * cannot be served. May throw when the stack is broken; the
         * caller treats that as a failed pair.
         */
        @Throws(Exception::class)
        fun createClient(sourceCode: String, targetCode: String): Client?

        interface Client {
            /** Downloads the pair's language pack if it is not on device yet. */
            fun downloadModel(callback: ResultCallback)

            /** Translates [text] with the already-created pair client. */
            fun translate(text: String, callback: TextCallback)

            fun close()
        }

        fun interface ResultCallback {
            fun onResult(success: Boolean, error: Throwable?)
        }

        fun interface TextCallback {
            fun onResult(translatedText: String?, error: Throwable?)
        }
    }

    private fun interface DownloadFailure {
        fun onDownloadFailed(error: Throwable?)
    }

    /** Told when a translation takes the English bridge (Pieza 6a). */
    fun interface PivotListener {
        fun onPivotUsed(sourceCode: String, targetCode: String)
    }

    private var mPivotListener: PivotListener? = null

    /** Registers the pivot observer (the subtitle service's strip line). */
    fun setPivotListener(listener: PivotListener?) {
        mPivotListener = listener
    }

    /**
     * Collapses one direct attempt's signals into a single settled
     * outcome. Every failure path of a direct attempt signals
     * unavailability first and failure second, in the same call;
     * the attempt settles only when the failure lands, so a routing
     * decision made on that failure never leaks a premature
     * unavailability to the caller. (The handler properties are
     * m-prefixed on purpose: named `onSuccess`, the success call
     * inside the override would resolve to the override itself and
     * the handler would never run.)
     */
    private class AttemptCallback(
        private val mOnSuccess: (String?) -> Unit,
        private val mOnFailure: (Throwable, Boolean) -> Unit
    ) : SubtitleTranslator.Callback {
        private var mSignalledUnavailable = false
        private var mSettled = false

        override fun onSuccess(translatedText: String?) {
            if (mSettled) return
            mSettled = true
            mOnSuccess(translatedText)
        }

        override fun onUnavailable() {
            mSignalledUnavailable = true
        }

        override fun onFailure(error: Throwable) {
            if (mSettled) return
            mSettled = true
            mOnFailure(error, mSignalledUnavailable)
        }
    }

    /** Callers waiting on one pair's in-flight pack download. */
    private class DownloadWaiters {
        val ready: MutableList<Runnable> = ArrayList()
        val failures: MutableList<DownloadFailure> = ArrayList()
    }

    private val mClients: MutableMap<String, Backend.Client> = HashMap()
    private val mDownloaded: MutableSet<String> = HashSet()
    private val mDownloading: MutableSet<String> = HashSet()
    private val mFailed: MutableSet<String> = HashSet()
    private val mPendingDownloads: MutableMap<String, DownloadWaiters> = HashMap()
    private var mGeneration = 0

    /** The pair's current download state, for status display. */
    @Synchronized
    fun pairState(sourceCode: String?, targetCode: String?): PairState {
        if (sourceCode == null || targetCode == null ||
            sourceCode == targetCode
        ) {
            return PairState.READY
        }
        if (!isSupportedCode(sourceCode) || !isSupportedCode(targetCode)) {
            return PairState.UNAVAILABLE
        }
        if (!mBackend.isAvailable()) return PairState.UNAVAILABLE
        val key = pairKey(sourceCode, targetCode)
        if (mFailed.contains(key)) return PairState.FAILED
        if (mDownloaded.contains(key)) return PairState.READY
        if (mDownloading.contains(key)) return PairState.DOWNLOADING
        return PairState.UNKNOWN
    }

    @Synchronized
    private fun isCurrentGeneration(reqGen: Int): Boolean {
        return reqGen == mGeneration
    }

    override fun translate(
        sourceText: String?,
        sourceLanguage: String?,
        targetLanguage: String?,
        callback: SubtitleTranslator.Callback
    ) {
        // A pair the engine already declared unservable this session
        // goes straight to its bridge legs when it has them: the
        // direct attempt would only re-report the latched failure.
        if (!sourceText.isNullOrEmpty() && sourceLanguage != null &&
            targetLanguage != null && sourceLanguage != targetLanguage &&
            pivotRoute(sourceLanguage, targetLanguage) ==
            SubtitlePivotPolicy.Route.PIVOT &&
            synchronized(this) {
                mFailed.contains(pairKey(sourceLanguage, targetLanguage))
            }
        ) {
            translateViaPivot(sourceText, sourceLanguage, targetLanguage, callback)
            return
        }
        translateDirect(
            sourceText, sourceLanguage, targetLanguage,
            AttemptCallback(
                mOnSuccess = { translated -> callback.onSuccess(translated) },
                mOnFailure = { error, signalledUnavailable ->
                    if (sourceText != null && sourceLanguage != null &&
                        targetLanguage != null &&
                        pivotRoute(sourceLanguage, targetLanguage) ==
                        SubtitlePivotPolicy.Route.PIVOT
                    ) {
                        translateViaPivot(
                            sourceText, sourceLanguage, targetLanguage, callback
                        )
                    } else {
                        signalFailure(callback, error, signalledUnavailable)
                    }
                }
            )
        )
    }

    /** The route a pair takes once its direct route is declared
     *  unservable: the bridge, when the engine is up, both codes are
     *  ones it can serve and [SubtitlePivotPolicy] allows the pair;
     *  direct — to fail declared — otherwise. */
    private fun pivotRoute(
        sourceCode: String?,
        targetCode: String?
    ): SubtitlePivotPolicy.Route {
        if (!mBackend.isAvailable()) return SubtitlePivotPolicy.Route.DIRECT
        if (!isSupportedCode(sourceCode) || !isSupportedCode(targetCode)) {
            return SubtitlePivotPolicy.Route.DIRECT
        }
        return SubtitlePivotPolicy.route(sourceCode, targetCode, directServable = false)
    }

    private fun signalFailure(
        callback: SubtitleTranslator.Callback,
        error: Throwable,
        signalledUnavailable: Boolean
    ) {
        if (signalledUnavailable) callback.onUnavailable()
        callback.onFailure(error)
    }

    /**
     * Runs a bridged translation (Pieza 6a): source → English →
     * target as two direct attempts in sequence. The request stays
     * ONE request for the caller — it completes with the final
     * leg's text, and a declared failure of either leg is the
     * request's declared failure (the service retires its cue
     * unpublished, its original kept in the session record — the
     * design's H1 rule, unchanged). A leg whose pair is still
     * downloading simply holds the request, as a direct attempt
     * does: no grace is consumed, because nothing here times out.
     */
    private fun translateViaPivot(
        sourceText: String,
        sourceLanguage: String,
        targetLanguage: String,
        callback: SubtitleTranslator.Callback
    ) {
        mPivotListener?.onPivotUsed(sourceLanguage, targetLanguage)
        val legs = SubtitlePivotPolicy.legs(
            sourceLanguage, targetLanguage, SubtitlePivotPolicy.Route.PIVOT
        )
        val first = legs[0]
        val second = legs[1]
        translateDirect(
            sourceText, first.first, first.second,
            AttemptCallback(
                mOnSuccess = { intermediate ->
                    translateDirect(
                        intermediate, second.first, second.second,
                        AttemptCallback(
                            mOnSuccess = { translated ->
                                callback.onSuccess(translated)
                            },
                            mOnFailure = { error, signalledUnavailable ->
                                signalFailure(callback, error, signalledUnavailable)
                            }
                        )
                    )
                },
                mOnFailure = { error, signalledUnavailable ->
                    signalFailure(callback, error, signalledUnavailable)
                }
            )
        )
    }

    private fun translateDirect(
        sourceText: String?,
        sourceLanguage: String?,
        targetLanguage: String?,
        callback: SubtitleTranslator.Callback
    ) {
        if (sourceText == null || sourceText.isEmpty()) {
            callback.onSuccess(sourceText)
            return
        }
        if (sourceLanguage == null || targetLanguage == null ||
            sourceLanguage == targetLanguage
        ) {
            callback.onSuccess(sourceText)
            return
        }
        if (!mBackend.isAvailable()) {
            callback.onUnavailable()
            callback.onFailure(IllegalStateException("ML Kit translation unavailable"))
            return
        }
        val reqGen = synchronized(this) { mGeneration }
        val key = pairKey(sourceLanguage, targetLanguage)
        val client = getOrCreateClient(key, sourceLanguage, targetLanguage, callback)
            ?: return
        val packDownloaded = synchronized(this) { mDownloaded.contains(key) }
        if (packDownloaded) {
            runTranslate(client, key, sourceText, reqGen, callback)
        } else {
            startDownload(
                client, key, reqGen,
                { runTranslate(client, key, sourceText, reqGen, callback) },
                { error ->
                    callback.onUnavailable()
                    callback.onFailure(
                        error ?: IllegalStateException("Download failed for " + key)
                    )
                }
            )
        }
    }

    private fun getOrCreateClient(
        key: String,
        sourceCode: String,
        targetCode: String,
        callback: SubtitleTranslator.Callback?
    ): Backend.Client? = synchronized(this) {
        if (mFailed.contains(key)) {
            if (callback != null) {
                callback.onUnavailable()
                callback.onFailure(IllegalStateException("Translator failed for " + key))
            }
            return null
        }
        val existing = mClients[key]
        if (existing != null) return existing
        if (!isSupportedCode(sourceCode) || !isSupportedCode(targetCode)) {
            if (callback != null) {
                callback.onUnavailable()
                callback.onFailure(
                    IllegalArgumentException("Unsupported language pair: " + key)
                )
            }
            return null
        }
        try {
            val created = mBackend.createClient(sourceCode, targetCode)
            if (created == null) {
                mFailed.add(key)
                if (callback != null) {
                    callback.onUnavailable()
                    callback.onFailure(
                        IllegalStateException("No translator client for " + key)
                    )
                }
                return null
            }
            mClients[key] = created
            created
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to create translator for " + key + "", t)
            mFailed.add(key)
            if (callback != null) {
                callback.onUnavailable()
                callback.onFailure(t)
            }
            null
        }
    }

    /**
     * Runs the pair's pack download, deduplicated per pair: when a
     * download for [key] is already in flight, the caller joins
     * its waiter list instead of launching a second
     * `downloadModel` on the same client, and every waiter is
     * served by that one download — `onReady` on success,
     * `onFailure` (when non-null) on failure, which also marks
     * the pair failed for the rest of the session.
     */
    private fun startDownload(
        client: Backend.Client,
        key: String,
        reqGen: Int,
        onReady: Runnable?,
        onFailure: DownloadFailure?
    ) {
        val waiters: DownloadWaiters
        synchronized(this) {
            val pending = mPendingDownloads[key]
            if (pending != null) {
                if (onReady != null) pending.ready.add(onReady)
                if (onFailure != null) pending.failures.add(onFailure)
                return
            }
            waiters = DownloadWaiters()
            if (onReady != null) waiters.ready.add(onReady)
            if (onFailure != null) waiters.failures.add(onFailure)
            mPendingDownloads[key] = waiters
            mDownloading.add(key)
        }
        client.downloadModel { success, error ->
            var aborted = false
            synchronized(this) {
                // A stale completion (the pair was cancelled and a new
                // download started since) must not touch the new
                // download's bookkeeping or serve its waiters.
                if (mPendingDownloads[key] !== waiters) {
                    aborted = true
                } else {
                    mPendingDownloads.remove(key)
                    mDownloading.remove(key)
                    if (reqGen != mGeneration) {
                        aborted = true
                    } else if (success) {
                        mDownloaded.add(key)
                        mFailed.remove(key)
                    } else {
                        mFailed.add(key)
                    }
                }
            }
            if (aborted) return@downloadModel
            if (reqGen != mGeneration) return@downloadModel
            if (success) {
                for (ready in waiters.ready) ready.run()
            } else {
                Log.w(
                    TAG,
                    "Language pack download failed for " + key + "",
                    error
                )
                for (failure in waiters.failures) {
                    failure.onDownloadFailed(error)
                }
            }
        }
    }

    private fun runTranslate(
        client: Backend.Client,
        key: String,
        sourceText: String,
        reqGen: Int,
        callback: SubtitleTranslator.Callback
    ) {
        client.translate(sourceText) { translated, error ->
            if (!isCurrentGeneration(reqGen)) return@translate
            if (error == null && translated != null) {
                callback.onSuccess(translated)
            } else {
                Log.w(TAG, "Translation failed for " + key + "", error)
                callback.onUnavailable()
                callback.onFailure(
                    error ?: IllegalStateException("Translation failed for " + key)
                )
            }
        }
    }

    /**
     * Downloads the pair's language pack ahead of a session so the
     * first live captions are already translated. Reports the visible
     * states through [cb]: downloading, then ready or
     * unavailable.
     */
    fun prewarm(sourceLanguage: String?, targetLanguage: String?, cb: PrewarmCallback?) {
        if (sourceLanguage == null || targetLanguage == null ||
            sourceLanguage == targetLanguage
        ) {
            cb?.onReady()
            return
        }
        if (!mBackend.isAvailable()) {
            cb?.onUnavailable()
            return
        }
        val reqGen = synchronized(this) { mGeneration }
        val key = pairKey(sourceLanguage, targetLanguage)
        val client = getOrCreateClient(key, sourceLanguage, targetLanguage, null)
        if (client == null) {
            cb?.onUnavailable()
            return
        }
        synchronized(this) {
            if (mDownloaded.contains(key)) {
                cb?.onReady()
                return
            }
        }
        cb?.onDownloading()
        startDownload(
            client, key, reqGen,
            { cb?.onReady() },
            { cb?.onUnavailable() }
        )
    }

    /** Notified by [prewarm]; every method after [onReady] is optional. */
    interface PrewarmCallback {
        fun onReady()

        fun onUnavailable() {
        }

        fun onDownloading() {
        }
    }

    override fun cancelAll() {
        synchronized(this) {
            mGeneration++
            for (client in mClients.values) {
                try {
                    client.close()
                } catch (ignored: Throwable) {
                }
            }
            mClients.clear()
            mDownloaded.clear()
            mDownloading.clear()
            mPendingDownloads.clear()
            mFailed.clear()
        }
    }

    companion object {
        private const val TAG = "OnDeviceSubtitleTranslator"

        /** Language codes the engine can serve (sources and targets the
         * subtitle screens can produce: [SubtitleTranslationTargets]). */
        private val SUPPORTED_CODES: Set<String> = HashSet(
            listOf("en", "es", "fr", "de", "it", "pt", "ru", "zh", "ja", "ko")
        )

        internal fun isSupportedCode(code: String?): Boolean {
            return code != null && SUPPORTED_CODES.contains(code)
        }

        private fun pairKey(sourceCode: String, targetCode: String): String {
            return sourceCode + ":" + targetCode
        }
    }
}
