package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.os.storage.StorageManager;

import java.io.File;

final class DeviceStorage {
    private DeviceStorage() {
    }

    static long availableBytes(Context context, File dir) {
        long usable = dir != null ? dir.getUsableSpace() : 0L;
        if (context == null) return Math.max(0L, usable);

        try {
            StorageManager storage =
                    (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            if (storage != null) {
                long allocatable = storage.getAllocatableBytes(StorageManager.UUID_DEFAULT);
                return Math.max(0L, Math.max(usable, allocatable));
            }
        } catch (Exception ignored) {
        }
        return Math.max(0L, usable);
    }
}
