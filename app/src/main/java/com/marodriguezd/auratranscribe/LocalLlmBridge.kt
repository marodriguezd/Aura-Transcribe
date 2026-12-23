package com.marodriguezd.auratranscribe

import android.util.Log

class LocalLlmBridge private constructor() {

    fun interface LibraryLoader {
        fun load(name: String)
    }

    companion object {
        private const val TAG = "LocalLlmBridge"

        const val DEFAULT_THREADS = 4
        const val MIN_THREADS = 1
        const val MAX_THREADS = 8
        const val DEFAULT_CONTEXT_SIZE = DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE
        const val MIN_CONTEXT_SIZE = 512
        const val MAX_CONTEXT_SIZE = 4096
        const val DEFAULT_MAX_TOKENS = 512
        const val MIN_MAX_TOKENS = 16
        const val MAX_MAX_TOKENS = 1024

        private val SYSTEM_LOADER = LibraryLoader { name -> System.loadLibrary(name) }

        @Volatile
        private var sLoader: LibraryLoader = SYSTEM_LOADER

        @Volatile
        private var sLoadAttempted = false

        /** When the last load attempt failed (B20): a transient
         *  failure used to disable the local engine for the whole
         *  process. A retry is allowed once the window passes —
         *  never per call, so a genuinely absent library is not
         *  dlopen-spammed either. */
        @Volatile
        private var sLoadFailedAtMs = 0L

        private const val LOAD_RETRY_WINDOW_MS = 30000L

        @Volatile
        private var sNativeLoaded = false

        @JvmStatic
        private fun ensureLoaded(): Boolean {
            if (sNativeLoaded) return true
            if (sLoadAttempted && !loadRetryDue()) return false
            synchronized(LocalLlmBridge::class.java) {
                if (sNativeLoaded) return true
                if (sLoadAttempted && !loadRetryDue()) return false
                sLoadAttempted = true
                val loader = sLoader
                try {
                    loader.load("c++_shared")
                } catch (ignored: UnsatisfiedLinkError) {
                } catch (ignored: SecurityException) {
                }
                try {
                    loader.load("aura_llm")
                    sNativeLoaded = true
                } catch (e: UnsatisfiedLinkError) {
                    Log.w(TAG, "libaura_llm.so unavailable: " + e.message)
                    sNativeLoaded = false
                } catch (e: SecurityException) {
                    Log.w(TAG, "libaura_llm.so unavailable: " + e.message)
                    sNativeLoaded = false
                }
                if (!sNativeLoaded) {
                    sLoadFailedAtMs = android.os.SystemClock.elapsedRealtime()
                }
                return sNativeLoaded
            }
        }

        @JvmStatic
        fun isNativeAvailable(): Boolean {
            return ensureLoaded()
        }

        @JvmStatic
        fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean {
            if (modelPath == null || modelPath.trim { it <= ' ' }.isEmpty()) return false
            if (!ensureLoaded()) return false
            return try {
                nativeLoadModel(
                    modelPath.trim { it <= ' ' },
                    clampThreads(threads),
                    clampContextSize(contextSize)
                )
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "nativeLoadModel unavailable: " + e.message)
                false
            }
        }

        @JvmStatic
        fun generate(systemPrompt: String?, userPrompt: String?, maxTokens: Int): String? {
            if (userPrompt == null || userPrompt.isEmpty()) return null
            if (!sNativeLoaded && !ensureLoaded()) return null
            val safeSystem = systemPrompt ?: ""
            return try {
                nativeGenerate(safeSystem, userPrompt, clampMaxTokens(maxTokens))
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "nativeGenerate unavailable: " + e.message)
                null
            }
        }

        /**
         * The last completed generation's measurements as reported by
         * the engine itself (key=value pairs: tokens, prompt, ms, tps,
         * gpu_layers, model_bytes), or null when no generation has
         * completed in this process or the native library is absent.
         */
        @JvmStatic
        fun lastGenerationStats(): String? {
            if (!sNativeLoaded && !ensureLoaded()) return null
            return try {
                nativeLastGenerationStats()?.takeIf { it.isNotEmpty() }
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "nativeLastGenerationStats unavailable: " + e.message)
                null
            }
        }

        @JvmStatic
        fun cancel() {
            if (!sNativeLoaded) return
            try {
                nativeCancel()
            } catch (ignored: UnsatisfiedLinkError) {
            }
        }

        @JvmStatic
        fun unload() {
            if (!sNativeLoaded) return
            try {
                nativeUnload()
            } catch (ignored: UnsatisfiedLinkError) {
            }
        }

        @JvmStatic
        fun unloadIfLoaded() {
            if (!sNativeLoaded) return
            unload()
        }

        @JvmStatic
        fun isLibraryLoadedForTest(): Boolean {
            return sNativeLoaded
        }

        @JvmStatic
        fun wasLoadAttemptedForTest(): Boolean {
            return sLoadAttempted
        }

        @JvmStatic
        fun resetForTest(loader: LibraryLoader?) {
            synchronized(LocalLlmBridge::class.java) {
                sLoadAttempted = false
                sNativeLoaded = false
                sLoadFailedAtMs = 0L
                sLoader = loader ?: SYSTEM_LOADER
            }
        }

        private fun loadRetryDue(): Boolean {
            return sLoadFailedAtMs > 0 &&
                android.os.SystemClock.elapsedRealtime() - sLoadFailedAtMs >= LOAD_RETRY_WINDOW_MS
        }

        @JvmStatic
        fun clampThreads(threads: Int): Int {
            if (threads <= 0) return DEFAULT_THREADS
            return Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads))
        }

        @JvmStatic
        fun clampContextSize(contextSize: Int): Int {
            if (contextSize <= 0) return DEFAULT_CONTEXT_SIZE
            return Math.max(MIN_CONTEXT_SIZE, Math.min(MAX_CONTEXT_SIZE, contextSize))
        }

        @JvmStatic
        fun clampMaxTokens(maxTokens: Int): Int {
            if (maxTokens <= 0) return DEFAULT_MAX_TOKENS
            return Math.max(MIN_MAX_TOKENS, Math.min(MAX_MAX_TOKENS, maxTokens))
        }

        @JvmStatic
        private external fun nativeLoadModel(modelPath: String, threads: Int, contextSize: Int): Boolean

        @JvmStatic
        private external fun nativeGenerate(systemPrompt: String, userPrompt: String, maxTokens: Int): String?

        @JvmStatic
        private external fun nativeLastGenerationStats(): String?

        private external fun nativeCancel()

        @JvmStatic
        private external fun nativeUnload()
    }
}
