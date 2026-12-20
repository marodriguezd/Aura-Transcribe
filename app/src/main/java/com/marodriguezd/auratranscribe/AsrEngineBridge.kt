package com.marodriguezd.auratranscribe

class AsrEngineBridge private constructor() {

    companion object {
        @Volatile
        private var sNativeLoaded = false

        @JvmStatic
        fun markNativeLoaded() {
            sNativeLoaded = true
        }

        @JvmStatic
        fun unloadIfIdle(): Boolean {
            if (!sNativeLoaded) return false
            return try {
                nativeUnloadIfIdle()
            } catch (ignored: UnsatisfiedLinkError) {
                false
            }
        }

        /**
         * Whether a finished dictation text is the scratch command
         * ("borra eso" / "scratch that") and nothing else — the native
         * half of the bubble's cross-dictation scratch. The deterministic
         * cleanup never erases a lone dictation, so the surface asks here,
         * before post-processing, and on `true` takes back its own
         * previous delivery instead of inserting the command as text. Any
         * failure (library not loaded, native error) answers `false`:
         * a detection problem must never delete user text or swallow a
         * dictation.
         */
        @JvmStatic
        fun isScratchCommand(text: String?): Boolean {
            if (text == null || text.isEmpty() || !sNativeLoaded) return false
            return try {
                nativeIsScratchCommand(text)
            } catch (ignored: Throwable) {
                false
            }
        }

        @JvmStatic
        fun wasNativeLoadedForTest(): Boolean {
            return sNativeLoaded
        }

        @JvmStatic
        fun resetForTest(loaded: Boolean) {
            sNativeLoaded = loaded
        }

        @JvmStatic
        private external fun nativeUnloadIfIdle(): Boolean

        @JvmStatic
        private external fun nativeIsScratchCommand(text: String): Boolean
    }
}
