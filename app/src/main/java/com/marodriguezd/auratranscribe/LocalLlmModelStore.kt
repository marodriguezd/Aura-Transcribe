package com.marodriguezd.auratranscribe

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID

class LocalLlmModelStore(filesDir: File?) {
    private val filesDir: File
    private val modelsDir: File

    init {
        if (filesDir == null) {
            throw IllegalArgumentException("filesDir must not be null")
        }
        this.filesDir = filesDir
        this.modelsDir = File(filesDir, LLM_MODELS_DIR)
    }

    class ModelEntry(
        @JvmField val name: String,
        @JvmField val sizeBytes: Long
    )

    fun getModelsDir(): File {
        return modelsDir
    }

    fun listModels(): List<ModelEntry> {
        if (!modelsDir.isDirectory) return emptyList()
        val files = modelsDir.listFiles()
        if (files == null || files.isEmpty()) return emptyList()
        files.sortWith(Comparator.comparing({ it.name }, String.CASE_INSENSITIVE_ORDER))
        val out = ArrayList<ModelEntry>()
        for (file in files) {
            if (!file.isFile || !isValidFileName(file.name)) continue
            out.add(ModelEntry(file.name, file.length()))
        }
        return out
    }

    val activeModelName: String
        get() {
            val raw = readMarkerString(ACTIVE_MODEL_MARKER)
        val t = raw?.trim { it <= ' ' } ?: ""
        return if (isValidFileName(t)) t else ""
    }

    fun resolveActiveModelFile(): File? {
        val name = activeModelName
        if (name.isEmpty()) return null
        val candidate = File(modelsDir, name)
        return if (isValidModelFile(candidate)) candidate else null
    }

    fun hasValidActiveModel(): Boolean {
        return resolveActiveModelFile() != null
    }

    fun setActiveModel(filename: String?): Boolean {
        if (filename == null || filename.trim { it <= ' ' }.isEmpty()) {
            return deleteMarker(ACTIVE_MODEL_MARKER)
        }
        return isValidFileName(filename) && writeMarkerAtomically(ACTIVE_MODEL_MARKER, filename)
    }

    fun deleteModel(filename: String?): Boolean {
        if (!isValidFileName(filename)) return false
        val name = filename!!
        val target = File(modelsDir, name)
        // The active marker goes first (B18): a crash between the
        // two deletes must not leave a marker naming a model that
        // is gone. And an already-absent model is the desired end
        // state, so it reports success, not failure.
        if (name == activeModelName) deleteMarker(ACTIVE_MODEL_MARKER)
        val deleted = !target.exists() || target.delete()
        return deleted && !target.exists()
    }

    fun importFromStream(input: InputStream?, displayName: String?): ModelImportHelper.ImportResult {
        return importFromStream(
            input, displayName, -1L, ModelImportHelper.MAX_MODEL_SIZE_BYTES, null
        )
    }

    fun importFromStream(
        input: InputStream?,
        displayName: String?,
        declaredSize: Long,
        progressListener: ModelImportHelper.ProgressListener?
    ): ModelImportHelper.ImportResult {
        return importFromStream(
            input, displayName, declaredSize,
            ModelImportHelper.MAX_MODEL_SIZE_BYTES, progressListener
        )
    }

    fun importFromStream(
        input: InputStream?,
        displayName: String?,
        declaredSize: Long,
        maxSizeBytes: Long,
        listener: ModelImportHelper.ProgressListener?
    ): ModelImportHelper.ImportResult {
        if (displayName == null || !isValidFileName(displayName)) {
            return ModelImportHelper.ImportResult.error("Invalid model filename")
        }
        if (input == null) return ModelImportHelper.ImportResult.error("Input stream is null")
        // A .litertlm file — the only format the stage serves since
        // M4 — has no cheap magic the import can check up front, so
        // its import is judged by name and size and the LiteRT-LM
        // engine itself is the load-time validator.
        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            return ModelImportHelper.ImportResult.error("Could not create llm_models directory")
        }
        val destFile = File(modelsDir, displayName)
        val tempFile = File(modelsDir, displayName + "." + UUID.randomUUID() + ".tmp")
        // This store owns the stream (copyToTemp does not close
        // its input, B19): closing it here closes the caller's
        // stream with it.
        val copied = input.use {
            ModelImportHelper.copyToTemp(it, tempFile, declaredSize, maxSizeBytes, listener)
        }
        if (!copied.success) return copied
        if (copied.bytesCopied < MIN_MODEL_BYTES) {
            tempFile.delete()
            return ModelImportHelper.ImportResult.error(
                copied.bytesCopied, "File is truncated (smaller than the minimum model size)"
            )
        }
        if (!promoteFile(tempFile, destFile)) {
            if (tempFile.exists()) tempFile.delete()
            return ModelImportHelper.ImportResult.error(
                copied.bytesCopied, "Failed to finalize imported model"
            )
        }
        return copied
    }

    private fun readMarkerString(markerName: String): String? {
        val file = File(filesDir, markerName)
        if (!file.isFile) return null
        try {
            return String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
        } catch (e: IOException) {
            return null
        }
    }

    private fun writeMarkerAtomically(markerName: String, value: String): Boolean {
        if (!filesDir.exists() && !filesDir.mkdirs()) return false
        val target = File(filesDir, markerName)
        val tmp = File(filesDir, markerName + "." + UUID.randomUUID() + ".tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(value.toByteArray(StandardCharsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            if (promoteFile(tmp, target)) return true
        } catch (ignored: IOException) {
        }
        if (tmp.exists()) tmp.delete()
        return false
    }

    private fun deleteMarker(markerName: String): Boolean {
        val target = File(filesDir, markerName)
        return !target.exists() || target.delete()
    }

    companion object {
        const val LLM_MODELS_DIR = "llm_models"
        const val ACTIVE_MODEL_MARKER = MarkerStore.PP_LOCAL_MODEL

        /** The truncation floor for a stored model file: the
         *  smallest size a model file can plausibly be, guarding
         *  `.litertlm` files against truncated copies. */
        const val MIN_MODEL_BYTES = 24

        /**
         * A storable model file name: a bare file name (no path
         * separators, no traversal, no control characters) ending in
         * `.litertlm` — the only extension the stage serves since
         * M4 retired the llama.cpp path (a `.gguf` file the user
         * still has on disk is simply not a model name any more: it
         * is neither listed nor loaded, and never deleted).
         */
        @JvmStatic
        fun isValidFileName(filename: String?): Boolean {
            if (filename == null) return false
            val t = filename.trim { it <= ' ' }
            if (t.isEmpty() || t != filename || t.length > 200) return false
            if (t.contains("/") || t.contains("\\") || t.contains("..")) return false
            for (i in t.indices) {
                if (t[i].code < 0x20 || t[i].code == 0x7F) return false
            }
            val lower = t.lowercase(Locale.ROOT)
            if (!lower.endsWith(".litertlm")) return false
            val stem = t.substring(0, t.length - ".litertlm".length)
            return stem.isNotEmpty() && stem != "."
        }

        /**
         * Whether an on-disk model file is structurally usable. A
         * `.litertlm` file has no magic readable this cheaply, so
         * presence past the truncation floor is the check and the
         * LiteRT-LM engine validates the content when it loads the
         * model.
         */
        @JvmStatic
        fun isValidModelFile(file: File?): Boolean {
            if (file == null || !isValidFileName(file.name)) return false
            return file.isFile && file.canRead() && file.length() >= MIN_MODEL_BYTES
        }

        private fun promoteFile(source: File, destination: File): Boolean {
            try {
                Files.move(
                    source.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                )
                return true
            } catch (e: AtomicMoveNotSupportedException) {
                try {
                    Files.move(
                        source.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                    return true
                } catch (ex: IOException) {
                    return false
                }
            } catch (e: IOException) {
                return false
            }
        }
    }
}
