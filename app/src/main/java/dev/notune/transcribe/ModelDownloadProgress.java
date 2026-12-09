package dev.notune.transcribe;

/** Progress and space policy of the verified speech-model download. */
final class ModelDownloadProgress {

    /** Space reserved on disk before a download starts (700 MiB). */
    static final long REQUIRED_BYTES = 700L * 1024 * 1024;

    private ModelDownloadProgress() {}

    /** Downloaded percentage, or -1 when the server did not report a length. */
    static int percent(long downloadedBytes, long totalBytes) {
        if (totalBytes <= 0) return -1;
        return (int) Math.min(100, downloadedBytes * 100 / totalBytes);
    }

    /** Throttles notifications to every even percentage (and the unknown one). */
    static boolean shouldNotify(int percent, int lastPercent) {
        return percent != lastPercent
                && (percent < 0 || percent % 2 == 0 || percent == 100);
    }

    static boolean hasEnoughSpace(long availableBytes) {
        return availableBytes >= REQUIRED_BYTES;
    }
}
