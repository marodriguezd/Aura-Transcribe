package com.marodriguezd.auratranscribe

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object MarkerFileHelper {
    private const val TAG = "MarkerFileHelper"
    const val TEMP_MARKER = ".tmp"
    const val MARKER_PAUSE_AUDIO = MarkerStore.PAUSE_AUDIO
    const val MARKER_AUTO_STOP = MarkerStore.AUTO_STOP
    const val MARKER_STOP_ON_HIDE = MarkerStore.STOP_ON_HIDE

    private val IF_ABSENT_LOCK = Any()

    @JvmStatic
    fun exists(context: Context?, fileName: String?): Boolean {
        if (context == null || fileName == null) return false
        return File(context.applicationContext.filesDir, fileName).exists()
    }

    /** Sets or clears a flag marker and returns whether the disk
     *  state afterwards is the requested one (AGENTS §19: a write's
     *  outcome is never silently discarded at this layer). */
    @JvmStatic
    fun setExists(context: Context?, fileName: String?, present: Boolean): Boolean {
        if (context == null || fileName == null) return false
        val file = File(context.applicationContext.filesDir, fileName)
        if (present) {
            if (!file.exists()) {
                try {
                    file.createNewFile()
                } catch (e: IOException) {
                    Log.e(TAG, "Failed to create marker file: " + fileName, e)
                }
            }
        } else {
            if (file.exists()) file.delete()
        }
        return file.exists() == present
    }

    @JvmStatic
    fun readString(context: Context?, fileName: String?, defaultValue: String?): String? {
        if (context == null || fileName == null) return defaultValue
        val file = File(context.applicationContext.filesDir, fileName)
        if (!file.isFile) return defaultValue
        try {
            return String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .trim { it <= ' ' }
        } catch (e: IOException) {
            Log.w(TAG, "Failed to read string marker: " + fileName, e)
            return defaultValue
        }
    }

    @JvmStatic
    fun writeString(context: Context?, fileName: String?, value: String?): Boolean {
        if (context == null || fileName == null) return false
        val dir = context.applicationContext.filesDir
        return writeStringToFile(dir, fileName, value)
    }

    @JvmStatic
    fun readInt(context: Context?, fileName: String?, defaultValue: Int): Int {
        val s = readString(context, fileName, null)
        if (s == null || s.isEmpty()) return defaultValue
        try {
            return s.toInt()
        } catch (e: NumberFormatException) {
            return defaultValue
        }
    }

    @JvmStatic
    fun writeInt(context: Context?, fileName: String?, value: Int): Boolean {
        return writeString(context, fileName, value.toString())
    }

    @JvmStatic
    fun delete(context: Context?, fileName: String?) {
        if (context == null || fileName == null) return
        val file = File(context.applicationContext.filesDir, fileName)
        if (file.exists()) file.delete()
    }

    @JvmStatic
    fun readStringFromFile(dir: File?, fileName: String?, defaultValue: String?): String? {
        if (dir == null || fileName == null) return defaultValue
        val file = File(dir, fileName)
        if (!file.isFile) return defaultValue
        try {
            return String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .trim { it <= ' ' }
        } catch (e: IOException) {
            return defaultValue
        }
    }

    @JvmStatic
    fun writeStringToFile(dir: File?, fileName: String?, value: String?): Boolean {
        if (dir == null || fileName == null) return false
        val file = File(dir, fileName)
        if (value == null || value.isEmpty()) {
            if (file.exists()) return file.delete()
            return true
        }
        val temp = File(dir, uniqueTempName(fileName))
        try {
            FileOutputStream(temp).use { os ->
                os.write(value.toByteArray(StandardCharsets.UTF_8))
                os.flush()
                os.fd.sync()
                if (!promoteAtomic(temp, file)) {
                    Log.e(TAG, "Failed to atomically promote marker file: " + fileName)
                    return false
                }
                return true
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write temporary marker file: " + fileName, e)
            return false
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun promoteAtomic(temp: File?, destination: File?): Boolean {
        if (temp == null || destination == null || !temp.exists()) return false
        try {
            Files.move(
                temp.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return true
        } catch (e: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    temp.toPath(), destination.toPath(),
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

    private fun uniqueTempName(fileName: String): String {
        return fileName + TEMP_MARKER + Thread.currentThread().id + "-" + System.nanoTime()
    }

    @JvmStatic
    fun readIntFromFile(dir: File?, fileName: String?, defaultValue: Int): Int {
        val s = readStringFromFile(dir, fileName, null)
        if (s == null || s.isEmpty()) return defaultValue
        try {
            return s.toInt()
        } catch (e: NumberFormatException) {
            return defaultValue
        }
    }

    @JvmStatic
    fun writeIntToFile(dir: File?, fileName: String?, value: Int): Boolean {
        return writeStringToFile(dir, fileName, value.toString())
    }

    @JvmStatic
    fun writeStringIfAbsentToFile(dir: File?, fileName: String?, value: String?): Boolean {
        if (dir == null || fileName == null) return false
        synchronized(IF_ABSENT_LOCK) {
            val file = File(dir, fileName)
            if (file.exists()) return false
            if (value == null || value.isEmpty()) return false
            val temp = File(dir, uniqueTempName(fileName))
            try {
                FileOutputStream(temp).use { os ->
                    os.write(value.toByteArray(StandardCharsets.UTF_8))
                    os.flush()
                    os.fd.sync()
                    try {
                        Files.move(
                            temp.toPath(), file.toPath(),
                            StandardCopyOption.ATOMIC_MOVE
                        )
                        return true
                    } catch (e: java.nio.file.FileAlreadyExistsException) {
                        return false
                    } catch (e: IOException) {
                        Log.e(TAG, "Failed to promote marker file: " + fileName, e)
                        return false
                    }
                }
            } catch (e: IOException) {
                Log.e(TAG, "Failed to write temporary marker file: " + fileName, e)
                return false
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    @JvmStatic
    fun writeStringIfAbsent(context: Context?, fileName: String?, value: String?): Boolean {
        if (context == null || fileName == null) return false
        val dir = context.applicationContext.filesDir
        return writeStringIfAbsentToFile(dir, fileName, value)
    }
}
