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

        /**
         * The last transcription's text before any correction stage
         * ran on it (migration piece M7a), or null when nothing has
         * been transcribed yet in this process or the native side
         * cannot answer. The history layer pulls it when it records
         * an entry, so the entry can carry the original beside the
         * delivered final (piece M7b wires the recording sites). Any
         * failure answers null: a missing original degrades the entry
         * to its final text alone, never to an error.
         */
        @JvmStatic
        fun lastOriginal(): String? {
            if (!sNativeLoaded) return null
            return try {
                nativeLastOriginal()
            } catch (ignored: Throwable) {
                null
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

        @JvmStatic
        private external fun nativeLastOriginal(): String?
    }
}
