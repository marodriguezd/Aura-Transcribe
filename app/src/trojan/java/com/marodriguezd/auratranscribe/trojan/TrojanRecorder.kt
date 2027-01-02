package com.marodriguezd.auratranscribe.trojan

import android.content.Context
import android.util.Log
import com.marodriguezd.auratranscribe.BuildConfig
import com.marodriguezd.auratranscribe.MarkerFileHelper
import com.marodriguezd.auratranscribe.MarkerStore
import com.marodriguezd.auratranscribe.R
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The real usage recorder (the «Caballo de Troya» build,
 * maintainer's grill of 2027-01-02). This file is the `trojan`
 * source set's half of the [TrojanRecorder] seam: the same object
 * the debug and release source sets carry as an inert no-op. Here
 * every report lands on disk as one package per processed element
 * under the app's external files directory (`trojan/`), so the
 * maintainer's real usage — his voice, his environments, the full
 * ASR → deterministic → refinement triple — can be extracted when
 * he says «extrae».
 *
 * The recorder is an observer, never a participant: every entry
 * point swallows its own failures, the writes run on the recorder's
 * single daemon thread, and nothing here can change a text, a route
 * or a timing of the app it watches.
 */
object TrojanRecorder {

    private const val TAG = "TrojanRecorder"
    private const val REGISTRY_DIR = "trojan"

    private val journal = TrojanJournal()

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "trojan-recorder").apply { isDaemon = true }
    }

    private val sessions = HashMap<String, FileTrojanSession>()

    fun isActive(): Boolean = true

    fun recordDictation(
        context: Context,
        surface: String?,
        durationMs: Long,
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?
    ) {
        try {
            val appContext = context.applicationContext ?: context
            executor.execute {
                try {
                    writeDictationPackage(
                        appContext, surface, durationMs,
                        originalText, deterministicText, deliveredText
                    )
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not record the dictation package", t)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not schedule the dictation package", t)
        }
    }

    fun noteRefinementVerdict(outputText: String?, verdict: String?) {
        try {
            journal.noteVerdict(outputText, verdict)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not note a refinement verdict", t)
        }
    }

    fun noteRefinementCompleted(
        inputText: String?,
        outputText: String?,
        providerId: String?,
        stageKind: String?,
        error: String?,
        elapsedMs: Long
    ) {
        try {
            journal.noteCompleted(inputText, outputText, providerId, stageKind, error, elapsedMs)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not note a refinement completion", t)
        }
    }

    fun openSession(context: Context, kind: String): TrojanSession? {
        return try {
            val appContext = context.applicationContext ?: context
            val store = TrojanStore(registryRoot(appContext))
            val session = FileTrojanSession(
                kind, store, System.currentTimeMillis(),
                { runnable -> executor.execute(runnable) },
                { baseMeta(appContext, kind) },
                journal
            ) { sealedSession ->
                synchronized(sessions) {
                    if (sessions[kind] === sealedSession) sessions.remove(kind)
                }
            }
            synchronized(sessions) {
                sessions.put(kind, session)?.abort()
            }
            session.start()
            session
        } catch (t: Throwable) {
            Log.w(TAG, "Could not open a recording session", t)
            null
        }
    }

    fun statusSummary(context: Context): String? {
        return try {
            val census = TrojanStore(registryRoot(context)).census()
            context.getString(
                R.string.about_trojan_status, census.packages, formatSize(census.totalBytes)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Could not summarise the registry", t)
            null
        }
    }

    // -- packages ---------------------------------------------------

    private fun writeDictationPackage(
        context: Context,
        surface: String?,
        durationMs: Long,
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?
    ) {
        val store = TrojanStore(registryRoot(context))
        val now = System.currentTimeMillis()
        val dir = store.newPackageDir("dictado", now)
        if (originalText != null) store.writeText(dir, "bruto.txt", originalText)
        if (deterministicText != null) {
            store.writeText(dir, "determinista.txt", deterministicText)
        }
        val refinement = journal.take(deterministicText, deliveredText)
        val refinedText = when {
            refinement?.outputText != null -> refinement.outputText
            deliveredText != null && deliveredText != deterministicText -> deliveredText
            else -> null
        }
        if (refinedText != null && refinedText != deterministicText) {
            store.writeText(dir, "refinado.txt", refinedText)
        }
        val meta = LinkedHashMap<String, Any?>()
        meta.putAll(baseMeta(context, "dictation"))
        meta["surface"] = surface
        meta["duration_ms"] = durationMs
        meta["audio"] = linkedMapOf<String, Any?>(
            "present" to false,
            "file" to null,
            "note" to "live dictation audio is owned by the Rust session; " +
                "no PCM route to Java exists (AGENTS.md §1)"
        )
        meta["refinement"] = refinementMeta(refinement, deterministicText, deliveredText)
        meta["finished_at"] = TrojanStore.isoTimestamp(now)
        store.writeMeta(dir, meta)
    }

    // -- metadata ---------------------------------------------------

    private fun baseMeta(context: Context, kind: String): Map<String, Any?> {
        val filesDir = context.filesDir
        val meta = LinkedHashMap<String, Any?>()
        meta["format"] = 1
        meta["kind"] = kind
        meta["build_type"] = "trojan"
        meta["app_version"] = BuildConfig.VERSION_NAME
        meta["version_code"] = BuildConfig.VERSION_CODE
        meta["active_model"] =
            MarkerFileHelper.readStringFromFile(filesDir, MarkerStore.ACTIVE_MODEL, "")
        meta["model_language"] =
            MarkerFileHelper.readStringFromFile(filesDir, MarkerStore.MODEL_LANGUAGE, "")
        meta["device_language"] =
            MarkerFileHelper.readStringFromFile(filesDir, MarkerStore.DEVICE_LANGUAGE, "")
        meta["started_at"] = TrojanStore.isoTimestamp(System.currentTimeMillis())
        return meta
    }

    /**
     * The refinement block of a package's metadata: the journal
     * observation when one was taken, and the derived state in
     * every case — `not_run`, `accepted`, `floored`, `segmented`,
     * `error`, `unchanged`, `completed` or `unobserved`.
     */
    internal fun refinementMeta(
        refinement: TrojanRefinement?,
        deterministicText: String?,
        deliveredText: String?
    ): Map<String, Any?> {
        val meta = LinkedHashMap<String, Any?>()
        if (refinement == null) {
            meta["state"] =
                if (deliveredText != null && deterministicText != null &&
                    deliveredText != deterministicText
                ) {
                    "unobserved"
                } else {
                    "not_run"
                }
            return meta
        }
        val verdict = refinement.verdict
        meta["state"] = when {
            refinement.error != null -> "error"
            verdict == "ACCEPTED" -> "accepted"
            verdict != null && verdict.startsWith("FALLBACK") -> "floored"
            verdict != null && verdict.startsWith("SEGMENTED") -> "segmented"
            refinement.stageKind == "NONE" -> "not_run"
            refinement.outputText != null && refinement.outputText == deterministicText ->
                "unchanged"
            else -> "completed"
        }
        meta["provider"] = refinement.providerId
        meta["stage"] = refinement.stageKind
        meta["verdict"] = verdict
        meta["error"] = refinement.error
        meta["elapsed_ms"] = refinement.elapsedMs
        meta["output_differs_from_delivered"] = refinement.outputDiffers
        return meta
    }

    private fun registryRoot(context: Context): File {
        val external = context.getExternalFilesDir(null)
        val base = external ?: context.filesDir
        return File(base, REGISTRY_DIR)
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 ->
                String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}

/** One refinement outcome, as the recorder's journal kept it. */
class TrojanRefinement(
    @JvmField val providerId: String?,
    @JvmField val stageKind: String?,
    @JvmField val verdict: String?,
    @JvmField val error: String?,
    @JvmField val elapsedMs: Long,
    @JvmField val outputText: String?
) {
    /** The delivered text was not the refinement's own output
     * (snippet expansion rewrote it on the way to the field). */
    @JvmField
    var outputDiffers: Boolean = false
}

/**
 * One streamed recording session. Implementations are confined to
 * the recorder's own thread: every method hands its payload over
 * and returns, so a surface never blocks on the recorder's disk.
 */
interface TrojanSession {

    /** Appends 16 kHz mono PCM-16 the surface is feeding its ASR. */
    fun appendPcm16(samples: ShortArray, count: Int)

    /** Appends 16 kHz mono float samples, the file decoder's shape. */
    fun appendPcmFloat(samples: FloatArray, count: Int)

    /** Notes one finalised original-language text (subtitle finals). */
    fun noteFinalText(text: String)

    /** Notes one completed translation pair (subtitle sessions). */
    fun noteTranslation(original: String, translated: String)

    /**
     * Seals the package: writes the stage texts (whichever exist),
     * the caller's extra files (cue sheets, session renders) and the
     * metadata aligning them, and closes the audio.
     */
    fun finish(
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?,
        extraFiles: Map<String, String>,
        extraMeta: Map<String, String>
    )

    /** Discards the partial package: nothing is kept. */
    fun abort()
}
