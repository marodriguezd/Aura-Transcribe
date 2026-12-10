package com.marodriguezd.auratranscribe;

/** Progress policy of the verified model downloads in the service. */
final class ModelDownloadProgress {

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
}
