package com.marodriguezd.auratranscribe

import android.util.Log

object NativeLibraries {

    @JvmStatic
    fun ensureAsrLoaded(tag: String?, warn: Boolean) {
        try {
            System.loadLibrary("c++_shared")
            System.loadLibrary("android_transcribe_app")
            AsrEngineBridge.markNativeLoaded()
        } catch (t: Throwable) {
            try {
                if (warn) {
                    Log.w(tag, "Failed to load native libraries", t)
                } else {
                    Log.e(tag, "Failed to load native libraries", t)
                }
            } catch (ignored: Throwable) {
            }
        }
    }
}
