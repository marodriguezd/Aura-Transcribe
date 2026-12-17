package com.marodriguezd.auratranscribe

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

object BoundedSourceCopy {
    const val MAX_SOURCE_FILE_BYTES: Long = 1L shl 30
    private const val BUFFER_BYTES = 64 * 1024

    class SourceTooLargeException(limitBytes: Long) :
        IOException("source exceeds the $limitBytes-byte import limit")

    @JvmStatic
    @Throws(IOException::class)
    fun copy(`in`: InputStream, out: OutputStream, maxBytes: Long, reportedSize: Long): Long {
        if (maxBytes <= 0) throw IllegalArgumentException("maxBytes must be positive: $maxBytes")

        if (reportedSize > maxBytes) throw SourceTooLargeException(maxBytes)
        val buf = ByteArray(BUFFER_BYTES)
        var copied = 0L
        var read: Int
        while ((`in`.read(buf)).also { read = it } != -1) {
            if (read > maxBytes - copied) throw SourceTooLargeException(maxBytes)
            out.write(buf, 0, read)
            copied += read
        }
        return copied
    }

    @JvmStatic
    @Throws(IOException::class)
    fun copyToFile(`in`: InputStream, dest: File, maxBytes: Long, reportedSize: Long): Long {
        var success = false
        try {
            val copied = FileOutputStream(dest).use { out ->
                copy(`in`, out, maxBytes, reportedSize)
            }
            success = true
            return copied
        } finally {
            if (!success) {
                // noinspection ResultOfMethodCallIgnored
                dest.delete()
            }
        }
    }
}
