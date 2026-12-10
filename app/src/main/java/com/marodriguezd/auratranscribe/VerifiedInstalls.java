package com.marodriguezd.auratranscribe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The "installed verified" record for catalog models.
 *
 * <p>Until now "verified" meant only "a file with the catalog's name
 * and exact size is here": the download service skipped re-downloading
 * such a file, the pack policy called the piece INSTALLED and the
 * loose-LLM dialog offered it for selection — yet nothing had ever
 * hashed it in this install, so a corrupt or swapped file of the
 * right size passed as the pinned model everywhere.
 *
 * <p>When {@link ModelDownloadService} installs a file whose SHA-256
 * it has just checked against the catalog pin, it leaves a sidecar
 * mark next to the model: {@code <model file name>.verified} holding
 * the verified hash. A check that wants to call a file verified then
 * has two honest options: trust a mark whose content matches the
 * catalog pin (cheap, no hashing), or — when there is no valid mark —
 * hash the file on demand via {@link #ensureVerified} and only then
 * treat it as verified (writing the mark for next time). A file that
 * fails the on-demand hash is not verified, whatever its name and
 * size say.
 *
 * <p>Manual imports never write a mark (they are not verified, and
 * the UI says so); importing over a previously verified file clears
 * its mark, because the mark vouched for the old bytes.
 */
public final class VerifiedInstalls {

    static final String MARK_SUFFIX = ".verified";

    private VerifiedInstalls() {}

    /** Sidecar file name for a model file name. */
    public static String markName(String modelFileName) {
        return modelFileName + MARK_SUFFIX;
    }

    /** The sidecar file sitting next to a model file. */
    public static File markFile(File modelFile) {
        return new File(modelFile.getParentFile(), markName(modelFile.getName()));
    }

    /** Pure: does this sidecar content vouch for the expected hash? */
    public static boolean markMatches(String markContent, String expectedSha256) {
        return markContent != null && expectedSha256 != null
                && markContent.trim().equalsIgnoreCase(expectedSha256.trim());
    }

    /**
     * Cheap trust check: the model file exists and carries a mark
     * whose content is the expected pinned hash. Reads only the tiny
     * sidecar, never the model itself.
     */
    public static boolean hasValidMark(File modelFile, String expectedSha256) {
        if (modelFile == null || !modelFile.isFile()) return false;
        File mark = markFile(modelFile);
        if (!mark.isFile()) return false;
        try {
            String content = new String(
                    Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8);
            return markMatches(content, expectedSha256);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Records that {@code modelFile}'s content was verified against
     * {@code sha256Hex}: unique temp + fsync + rename, the same
     * discipline as the settings markers. Best effort — a failed mark
     * only means the next check hashes again.
     */
    public static boolean writeMark(File modelFile, String sha256Hex) {
        if (modelFile == null || sha256Hex == null) return false;
        File dir = modelFile.getParentFile();
        if (dir == null) return false;
        File target = markFile(modelFile);
        File tmp = new File(dir, target.getName() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(sha256Hex.trim().getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            if (tmp.renameTo(target)) return true;
            if (target.exists()) target.delete();
            return tmp.renameTo(target);
        } catch (IOException e) {
            if (tmp.exists()) tmp.delete();
            return false;
        }
    }

    /**
     * Full verification: a valid mark settles it; otherwise the file
     * is hashed now and compared against the catalog pin, and a match
     * earns the mark. Returns whether the file may be treated as the
     * verified catalog model. Runs file hashing — call it off the
     * main thread.
     */
    public static boolean ensureVerified(File modelFile, String expectedSha256) {
        if (modelFile == null || !modelFile.isFile()) return false;
        if (hasValidMark(modelFile, expectedSha256)) return true;
        final String actual;
        try {
            actual = FileSha256.sha256Hex(modelFile);
        } catch (IOException e) {
            return false;
        }
        if (!ModelDownloadCatalog.hashMatches(expectedSha256, actual)) return false;
        writeMark(modelFile, expectedSha256);
        return true;
    }

    /** Drops the mark (the file it vouched for is gone or replaced). */
    public static void clearMark(File modelFile) {
        if (modelFile == null) return;
        File mark = markFile(modelFile);
        if (mark.exists()) mark.delete();
    }
}
