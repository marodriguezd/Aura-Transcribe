package com.marodriguezd.auratranscribe

/** Progress policy of the verified model downloads in the service. */
object ModelDownloadProgress {

    /** Downloaded percentage, or -1 when the server did not report a length. */
    @JvmStatic
    fun percent(downloadedBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0) return -1
        return Math.min(100L, downloadedBytes * 100 / totalBytes).toInt()
    }

    /** Throttles notifications to every even percentage (and the unknown one). */
    @JvmStatic
    fun shouldNotify(percent: Int, lastPercent: Int): Boolean =
        percent != lastPercent
            && (percent < 0 || percent % 2 == 0 || percent == 100)
}
