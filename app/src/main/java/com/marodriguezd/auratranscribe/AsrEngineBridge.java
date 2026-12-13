package com.marodriguezd.auratranscribe;

public final class AsrEngineBridge {
    private static volatile boolean sNativeLoaded = false;

    private AsrEngineBridge() {
    }

    static void markNativeLoaded() {
        sNativeLoaded = true;
    }

    public static boolean unloadIfIdle() {
        if (!sNativeLoaded) return false;
        try {
            return nativeUnloadIfIdle();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    /**
     * Applies the persistent dictionary (custom words and
     * {@code wrong => right} pairs) to a finished dictation text — the
     * native half of {@link FinalDictionaryStage}. Any failure (library
     * not loaded, native error) returns the text unchanged: a dictionary
     * problem must never cost the user their dictation.
     */
    public static String correctFinalText(String text) {
        if (text == null || text.isEmpty() || !sNativeLoaded) return text;
        try {
            String corrected = nativeCorrectText(text);
            return corrected != null ? corrected : text;
        } catch (Throwable ignored) {
            return text;
        }
    }

    /**
     * Whether a finished dictation text is the scratch command
     * ("borra eso" / "scratch that") and nothing else — the native
     * half of the bubble's cross-dictation scratch. The deterministic
     * cleanup never erases a lone dictation, so the surface asks here,
     * before post-processing, and on {@code true} takes back its own
     * previous delivery instead of inserting the command as text. Any
     * failure (library not loaded, native error) answers {@code false}:
     * a detection problem must never delete user text or swallow a
     * dictation.
     */
    public static boolean isScratchCommand(String text) {
        if (text == null || text.isEmpty() || !sNativeLoaded) return false;
        try {
            return nativeIsScratchCommand(text);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean wasNativeLoadedForTest() {
        return sNativeLoaded;
    }

    static void resetForTest(boolean loaded) {
        sNativeLoaded = loaded;
    }

    private static native boolean nativeUnloadIfIdle();

    private static native String nativeCorrectText(String text);

    private static native boolean nativeIsScratchCommand(String text);
}
