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
         * Applies the persistent dictionary (custom words and
         * `wrong => right` pairs) to a finished dictation text — the
         * native half of [FinalDictionaryStage]. Any failure (library
         * not loaded, native error) returns the text unchanged: a dictionary
         * problem must never cost the user their dictation.
         */
        @JvmStatic
        fun correctFinalText(text: String?): String? {
            if (text == null || text.isEmpty() || !sNativeLoaded) return text
            return try {
                nativeCorrectText(text) ?: text
            } catch (ignored: Throwable) {
                text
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
        private external fun nativeCorrectText(text: String): String?

        @JvmStatic
        private external fun nativeIsScratchCommand(text: String): Boolean
    }
}
