package com.marodriguezd.auratranscribe

import android.util.Log
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel

/**
 * The downloaded translation packs' store seam (live-subtitles
 * design, Pieza 6b; grill T4): listing and deleting the language
 * models ML Kit keeps on the device, so the subtitle start screen
 * can show what first use has downloaded and let the user remove
 * it again. Downloads stay where they already live — the
 * translator's first-use path and this screen's prewarm; this
 * seam is only the management half.
 *
 * ML Kit's remote-model API is the store: [RemoteModelManager]
 * enumerates the downloaded [TranslateRemoteModel]s and deletes
 * them by model. Both classes ship in the artifacts the project
 * already compiles — `TranslateRemoteModel` in
 * `com.google.mlkit:translate` 17.0.3 itself and
 * `RemoteModelManager` in its pinned transitive
 * `com.google.mlkit:common` 18.11.0 (design L5, verified against
 * the pinned AARs) — so the seam needs no new dependency.
 *
 * What the API hands back is per language, not per pair: a
 * [TranslateRemoteModel] names one language, and that language's
 * pack serves every pair touching it. [SubtitlePackPolicy]
 * decides which of the reported languages the surface lists.
 * Callbacks may fire on any thread.
 */
interface SubtitlePackStore {

    /**
     * The downloaded packs' language codes, raw and unfiltered
     * ([SubtitlePackPolicy.listableCodes] decides what is
     * listed), or `null` with an error when the store cannot be
     * read on this device.
     */
    fun downloadedLanguages(callback: ListCallback)

    /**
     * Deletes one language's downloaded pack. Deleting a pack
     * that is not downloaded is a no-op success at the store;
     * the surface refreshes its list either way.
     */
    fun deleteLanguage(code: String, callback: ResultCallback)

    fun interface ListCallback {
        fun onResult(codes: List<String>?, error: Throwable?)
    }

    fun interface ResultCallback {
        fun onResult(success: Boolean, error: Throwable?)
    }
}

/**
 * Production [SubtitlePackStore] over ML Kit's
 * [RemoteModelManager] (proprietary Google SDK, the §13-sanctioned
 * ML Kit exception; its terms are inventoried in
 * THIRD_PARTY_NOTICES.md §4). On a device without Play Services
 * the calls fail and the surface shows its error state — the same
 * posture the translator takes.
 */
internal class MlKitSubtitlePackStore : SubtitlePackStore {

    override fun downloadedLanguages(callback: SubtitlePackStore.ListCallback) {
        try {
            RemoteModelManager.getInstance()
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .addOnSuccessListener { models ->
                    val codes = ArrayList<String>(models.size)
                    for (model in models) codes.add(model.language)
                    callback.onResult(codes, null)
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Could not list downloaded translation packs", e)
                    callback.onResult(null, e)
                }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not list downloaded translation packs", t)
            callback.onResult(null, t)
        }
    }

    override fun deleteLanguage(
        code: String,
        callback: SubtitlePackStore.ResultCallback
    ) {
        val constant = MlKitTranslationBackend.languageConstant(code)
        if (constant == null) {
            callback.onResult(
                false,
                IllegalArgumentException("Unsupported language code: $code")
            )
            return
        }
        try {
            val model = TranslateRemoteModel.Builder(constant).build()
            RemoteModelManager.getInstance().deleteDownloadedModel(model)
                .addOnSuccessListener { callback.onResult(true, null) }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Could not delete the $code translation pack", e)
                    callback.onResult(false, e)
                }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not delete the $code translation pack", t)
            callback.onResult(false, t)
        }
    }

    private companion object {
        private const val TAG = "MlKitSubtitlePackStore"
    }
}
