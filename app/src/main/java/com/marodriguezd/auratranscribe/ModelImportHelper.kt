package com.marodriguezd.auratranscribe

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object ModelImportHelper {
    private const val TAG = "ModelImportHelper"
    const val MAX_MODEL_SIZE_BYTES: Long = 4L * 1024 * 1024 * 1024L
    const val BUFFER_SIZE: Int = 1024 * 1024

    /** Whether the first four bytes are the GGUF magic ("GGUF").
     *  The ASR model import checks it (the ASR engines serve GGUF
     *  files); it lived on the LLM store until M4 made the LLM
     *  stage `.litertlm`-only. */
    @JvmStatic
    fun isValidGgufMagic(first4: ByteArray?): Boolean {
        return first4 != null && first4.size >= 4
            && first4[0].toInt() == 0x47 && first4[1].toInt() == 0x47
            && first4[2].toInt() == 0x55 && first4[3].toInt() == 0x46
    }

    fun interface ProgressListener {
        fun onProgress(bytesCopied: Long, declaredSize: Long)
    }

    class ImportResult(
        @JvmField val success: Boolean,
        @JvmField val bytesCopied: Long,
        @JvmField val errorMessage: String?,
    ) {
        companion object {
            @JvmStatic
            fun ok(bytesCopied: Long): ImportResult {
                return ImportResult(true, bytesCopied, null)
            }

            @JvmStatic
            fun error(message: String?): ImportResult {
                return ImportResult(false, 0L, message)
            }

            @JvmStatic
            fun error(bytesCopied: Long, message: String?): ImportResult {
                return ImportResult(false, bytesCopied, message)
            }
        }
    }

    @JvmStatic
    fun copyAndPromote(
        `in`: InputStream?,
        destFile: File?,
        tempFile: File?,
        declaredSize: Long,
        progressListener: ProgressListener?,
    ): ImportResult {
        return copyAndPromote(
            `in`, destFile, tempFile, declaredSize, MAX_MODEL_SIZE_BYTES, progressListener
        )
    }

    @JvmStatic
    fun copyAndPromote(
        `in`: InputStream?,
        destFile: File?,
        tempFile: File?,
        declaredSize: Long,
        maxSizeBytes: Long,
        progressListener: ProgressListener?,
    ): ImportResult {
        if (destFile == null || tempFile == null) {
            return ImportResult.error("Destination or temporary file is null")
        }
        val copied = copyToTemp(`in`, tempFile, declaredSize, maxSizeBytes, progressListener)
        if (!copied.success) return copied
        if (!promote(tempFile, destFile)) {
            if (tempFile.exists()) tempFile.delete()
            return ImportResult.error(
                copied.bytesCopied,
                "Failed to promote imported model file to destination: " + destFile.name,
            )
        }
        return copied
    }

    /** Copies [in] into [tempFile] under the size bound. The
     *  caller keeps ownership of [in] and closes it (B19). */
    @JvmStatic
    fun copyToTemp(
        `in`: InputStream?,
        tempFile: File,
        declaredSize: Long,
        maxSizeBytes: Long,
        progressListener: ProgressListener?,
    ): ImportResult {
        if (`in` == null) return ImportResult.error("Input stream is null")
        if (declaredSize > maxSizeBytes) {
            return ImportResult.error(
                "Declared size (" + declaredSize + " bytes) exceeds maximum limit (" +
                    maxSizeBytes + " bytes)"
            )
        }
        var copied = 0L
        var copySucceeded = false
        try {
            val parent = tempFile.parentFile
            if (parent != null) parent.mkdirs()
            FileOutputStream(tempFile).use { out ->
                val buf = ByteArray(BUFFER_SIZE)
                var read: Int
                while ((`in`.read(buf)).also { read = it } != -1) {
                    if (read <= 0) continue
                    if (copied + read > maxSizeBytes) {
                        return ImportResult.error(
                            copied,
                            "Model exceeds maximum allowed size of " + maxSizeBytes + " bytes",
                        )
                    }
                    out.write(buf, 0, read)
                    copied += read
                    progressListener?.onProgress(copied, declaredSize)
                }
                out.flush()
                out.fd.sync()
            }
            if (copied == 0L) return ImportResult.error(0L, "Imported model file is empty (0 bytes)")
            copySucceeded = true
        } catch (e: IOException) {
            return ImportResult.error(copied, "Failed to read or write model data: " + e.message)
        } catch (e: RuntimeException) {
            // A throwing progress listener aborted the copy (B19):
            // the import fails as a result, never as a propagation
            // into the caller.
            return ImportResult.error(copied, "Import listener failed: " + e.message)
        } finally {
            if (!copySucceeded && tempFile.exists()) tempFile.delete()
        }
        return ImportResult.ok(copied)
    }

    /**
     * The picked file's display name from the Storage Access Framework,
     * or null when the provider does not report one. Shared by every
     * import path (feat/app-layer-dedup): before this helper the same
     * cursor query was copied in [ModelsActivity],
     * [LocalModelSettings] and (for the size) [TranscribeFileActivity],
     * with subtly different projections.
     * Callers keep their own fallback and name handling.
     */
    @JvmStatic
    fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        try {
            resolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query display name", e)
        }
        return null
    }

    /**
     * The picked file's declared size in bytes from the Storage Access
     * Framework, or -1 when the provider does not report one.
     */
    @JvmStatic
    fun queryFileSize(resolver: ContentResolver, uri: Uri): Long {
        try {
            resolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) return cursor.getLong(idx)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query file size", e)
        }
        return -1L
    }

    private fun promote(source: File?, destination: File?): Boolean {
        if (source == null || !source.exists() || destination == null) return false
        try {
            Files.move(
                source.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
            return true
        } catch (e: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING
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
