package com.marodriguezd.auratranscribe

import android.util.Log

object NativeLibraries {

    @JvmStatic
    fun ensureAsrLoaded(tag: String?, warn: Boolean) {
        // CrispASR (M1) ships as its own library chain next to the
        // engine. Preload it in dependency order, in its own try/catch:
        // a CrispASR load problem is logged here and must never take
        // the transcribe-cpp path down with it. (In every build the
        // Gradle gate packages, these libraries are present — the main
        // library links libcrispasr, so its load below is what would
        // surface a broken package, as with any required library.)
        try {
            System.loadLibrary("omp")
            System.loadLibrary("ggml-base")
            System.loadLibrary("ggml-cpu")
            System.loadLibrary("ggml")
            System.loadLibrary("crispasr")
        } catch (t: Throwable) {
            try {
                Log.w(tag, "CrispASR libraries failed to load; Cohere models will be unavailable", t)
            } catch (ignored: Throwable) {
            }
        }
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
