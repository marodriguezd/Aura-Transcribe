package com.marodriguezd.auratranscribe

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException

object FileSha256 {

    @JvmStatic
    @Throws(IOException::class)
    fun sha256Hex(file: File): String =
        FileInputStream(file).use { sha256Hex(it) }

    @JvmStatic
    @Throws(IOException::class)
    fun sha256Hex(input: InputStream): String {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) digest.update(buffer, 0, read)
            return toHex(digest.digest())
        } catch (e: NoSuchAlgorithmException) {
            throw IOException("SHA-256 unavailable", e)
        }
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(Character.forDigit((b.toInt() shr 4) and 0xf, 16))
            sb.append(Character.forDigit(b.toInt() and 0xf, 16))
        }
        return sb.toString()
    }
}
