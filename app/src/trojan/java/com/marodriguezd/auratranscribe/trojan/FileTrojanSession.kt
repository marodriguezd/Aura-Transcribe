package com.marodriguezd.auratranscribe.trojan

import java.io.File

/**
 * The streamed session behind [TrojanRecorder.openSession]: the
 * file decoder and the subtitle service feed it audio and text
 * events as they process, and [finish] seals the package.
 *
 * Every method hands its payload to the recorder's single-thread
 * executor and returns: surfaces never block on the recorder's
 * disk, array payloads are copied before the hand-off (the callers
 * reuse their buffers), and all session state is touched only on
 * that executor, in call order. A session the surface forgets to
 * seal keeps no `meta.json` and is ignored by extraction; opening
 * a new session of the same kind aborts the previous one.
 */
internal class FileTrojanSession(
    private val kind: String,
    private val store: TrojanStore,
    private val startMillis: Long,
    private val post: (Runnable) -> Unit,
    private val baseMeta: () -> Map<String, Any?>,
    private val journal: TrojanJournal,
    private val onSealed: (FileTrojanSession) -> Unit
) : TrojanSession {

    private var dir: File? = null
    private var wav: TrojanStore.WavWriter? = null
    private val finals = ArrayList<String>()
    private val translations = ArrayList<Pair<String, String>>()
    private var sealed = false

    /** Creates the package directory and its audio file. */
    fun start() {
        post(Runnable {
            if (sealed) return@Runnable
            val packageDir = store.newPackageDir(dirSuffix(kind), startMillis)
            dir = packageDir
            wav = TrojanStore.WavWriter(File(packageDir, TrojanStore.AUDIO_FILE))
        })
    }

    override fun appendPcm16(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val copy = samples.copyOf(count)
        post(Runnable { if (!sealed) wav?.appendPcm16(copy, copy.size) })
    }

    override fun appendPcmFloat(samples: FloatArray, count: Int) {
        if (count <= 0) return
        val copy = samples.copyOf(count)
        post(Runnable { if (!sealed) wav?.appendPcmFloat(copy, copy.size) })
    }

    override fun noteFinalText(text: String) {
        post(Runnable { if (!sealed) finals.add(text) })
    }

    override fun noteTranslation(original: String, translated: String) {
        post(Runnable { if (!sealed) translations.add(original to translated) })
    }

    override fun finish(
        originalText: String?,
        deterministicText: String?,
        deliveredText: String?,
        extraFiles: Map<String, String>,
        extraMeta: Map<String, String>
    ) {
        val filesCopy = LinkedHashMap(extraFiles)
        val metaCopy = LinkedHashMap(extraMeta)
        post(Runnable {
            if (sealed) return@Runnable
            sealed = true
            try {
                val packageDir = dir ?: return@Runnable
                wav?.close()
                val samples = wav?.samples ?: 0L

                val joinedFinals = if (finals.isEmpty()) null
                    else finals.joinToString(" ")
                val bruto = originalText ?: deterministicText ?: joinedFinals
                val determinista = deterministicText ?: joinedFinals
                if (bruto != null) store.writeText(packageDir, "bruto.txt", bruto)
                if (determinista != null) {
                    store.writeText(packageDir, "determinista.txt", determinista)
                }

                val refinement = journal.take(determinista, deliveredText)
                val refinedText = when {
                    refinement?.outputText != null -> refinement.outputText
                    deliveredText != null && deliveredText != determinista -> deliveredText
                    else -> null
                }
                if (refinedText != null && refinedText != determinista) {
                    store.writeText(packageDir, "refinado.txt", refinedText)
                }

                if (translations.isNotEmpty()) {
                    val pairs = translations.map { (original, translated) ->
                        linkedMapOf<String, Any?>(
                            "original" to original, "translated" to translated
                        )
                    }
                    store.writeText(
                        packageDir, "traducciones.json",
                        TrojanStore.renderJsonValue(pairs)
                    )
                }
                for ((name, content) in filesCopy) {
                    store.writeText(packageDir, name, content)
                }

                val meta = LinkedHashMap<String, Any?>()
                meta.putAll(baseMeta())
                meta["audio"] = linkedMapOf<String, Any?>(
                    "present" to (samples > 0),
                    "file" to if (samples > 0) TrojanStore.AUDIO_FILE else null,
                    "samples" to samples,
                    "duration_ms" to samples * 1000 / TrojanStore.WavWriter.SAMPLE_RATE,
                    "sample_rate" to TrojanStore.WavWriter.SAMPLE_RATE
                )
                meta["refinement"] = TrojanRecorder.refinementMeta(
                    refinement, determinista, deliveredText
                )
                for ((key, value) in metaCopy) meta[key] = value
                meta["finished_at"] = TrojanStore.isoTimestamp(System.currentTimeMillis())
                store.writeMeta(packageDir, meta)
            } finally {
                onSealed(this)
            }
        })
    }

    override fun abort() {
        post(Runnable {
            if (sealed) return@Runnable
            sealed = true
            try {
                wav?.abandon()
                dir?.let { store.deletePackage(it) }
            } finally {
                onSealed(this)
            }
        })
    }

    companion object {
        /** The directory-name suffix of a session kind. */
        fun dirSuffix(kind: String): String = when (kind) {
            "file" -> "fichero"
            "subtitles" -> "subtitulos"
            else -> kind
        }
    }
}
