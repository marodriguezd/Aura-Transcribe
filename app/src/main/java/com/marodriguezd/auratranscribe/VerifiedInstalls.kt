package com.marodriguezd.auratranscribe

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * The "installed verified" record for catalog models.
 *
 * Until now "verified" meant only "a file with the catalog's name
 * and exact size is here": the download service skipped re-downloading
 * such a file, the pack policy called the piece INSTALLED and the
 * loose-LLM dialog offered it for selection — yet nothing had ever
 * hashed it in this install, so a corrupt or swapped file of the
 * right size passed as the pinned model everywhere.
 *
 * When `ModelDownloadService` installs a file whose SHA-256
 * it has just checked against the catalog pin, it leaves a sidecar
 * mark next to the model: `<model file name>.verified` holding
 * the verified hash. A check that wants to call a file verified then
 * has two honest options: trust a mark whose content matches the
 * catalog pin (cheap, no hashing), or — when there is no valid mark —
 * hash the file on demand via [ensureVerified] and only then
 * treat it as verified (writing the mark for next time). A file that
 * fails the on-demand hash is not verified, whatever its name and
 * size say.
 *
 * Manual imports never write a mark (they are not verified, and
 * the UI says so); importing over a previously verified file clears
 * its mark, because the mark vouched for the old bytes.
 */
object VerifiedInstalls {
    const val MARK_SUFFIX = ".verified"

    /** Sidecar file name for a model file name. */
    @JvmStatic
    fun markName(modelFileName: String?): String {
        return modelFileName + MARK_SUFFIX
    }

    /** The sidecar file sitting next to a model file. */
    @JvmStatic
    fun markFile(modelFile: File): File {
        return File(modelFile.parentFile, markName(modelFile.name))
    }

    /** Pure: does this sidecar content vouch for the expected hash? */
    @JvmStatic
    fun markMatches(markContent: String?, expectedSha256: String?): Boolean {
        return markContent != null && expectedSha256 != null
            && markContent.trim { it <= ' ' }
                .equals(expectedSha256.trim { it <= ' ' }, ignoreCase = true)
    }

    /**
     * Cheap trust check: the model file exists and carries a mark
     * whose content is the expected pinned hash. Reads only the tiny
     * sidecar, never the model itself.
     */
    @JvmStatic
    fun hasValidMark(modelFile: File?, expectedSha256: String?): Boolean {
        if (modelFile == null || !modelFile.isFile) return false
        val mark = markFile(modelFile)
        if (!mark.isFile) return false
        try {
            val content = String(
                Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8
            )
            return markMatches(content, expectedSha256)
        } catch (e: IOException) {
            return false
        }
    }

    /**
     * Records that `modelFile`'s content was verified against
     * `sha256Hex`: unique temp + fsync + rename, the same
     * discipline as the settings markers. Best effort — a failed mark
     * only means the next check hashes again.
     */
    @JvmStatic
    fun writeMark(modelFile: File?, sha256Hex: String?): Boolean {
        if (modelFile == null || sha256Hex == null) return false
        val dir = modelFile.parentFile ?: return false
        val target = markFile(modelFile)
        // A unique tmp name per call: a fixed one let two marking
        // flows share (and corrupt) the same scratch file (B12).
        val tmp = File(dir, target.name + ".tmp-" + java.util.UUID.randomUUID())
        try {
            FileOutputStream(tmp).use { out ->
                out.write(sha256Hex.trim { it <= ' ' }.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (tmp.renameTo(target)) return true
            if (target.exists()) target.delete()
            return tmp.renameTo(target)
        } catch (e: IOException) {
            if (tmp.exists()) tmp.delete()
            return false
        }
    }

    /**
     * Full verification: a valid mark settles it; otherwise the file
     * is hashed now and compared against the catalog pin, and a match
     * earns the mark. Returns whether the file may be treated as the
     * verified catalog model. Runs file hashing — call it off the
     * main thread.
     */
    @JvmStatic
    fun ensureVerified(modelFile: File?, expectedSha256: String?): Boolean {
        if (modelFile == null || !modelFile.isFile) return false
        if (hasValidMark(modelFile, expectedSha256)) return true
        val actual: String
        try {
            actual = FileSha256.sha256Hex(modelFile)
        } catch (e: IOException) {
            return false
        }
        if (!ModelDownloadCatalog.hashMatches(expectedSha256, actual)) return false
        writeMark(modelFile, expectedSha256)
        // The mark vouches for the bytes hashed above; if the file
        // changed while the mark was being written, the mark would
        // vouch for content nobody verified (B13). Re-hash and let
        // the second reading decide; on a mismatch the mark goes.
        // (A change after this second hash is a later replacement,
        // which clearMark exists for.)
        val after: String
        try {
            after = FileSha256.sha256Hex(modelFile)
        } catch (e: IOException) {
            clearMark(modelFile)
            return false
        }
        if (!ModelDownloadCatalog.hashMatches(expectedSha256, after)) {
            clearMark(modelFile)
            return false
        }
        return true
    }

    /** Drops the mark (the file it vouched for is gone or replaced). */
    @JvmStatic
    fun clearMark(modelFile: File?) {
        if (modelFile == null) return
        val mark = markFile(modelFile)
        if (mark.exists()) mark.delete()
    }
}
