package com.marodriguezd.auratranscribe

import android.content.Context
import android.os.storage.StorageManager
import java.io.File

object DeviceStorage {

    @JvmStatic
    fun availableBytes(context: Context?, dir: File?): Long {
        val usable = if (dir != null) dir.usableSpace else 0L
        if (context == null) return Math.max(0L, usable)

        try {
            val storage =
                context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (storage != null) {
                val allocatable = storage.getAllocatableBytes(StorageManager.UUID_DEFAULT)
                return Math.max(0L, Math.max(usable, allocatable))
            }
        } catch (ignored: Exception) {
        }
        return Math.max(0L, usable)
    }
}
