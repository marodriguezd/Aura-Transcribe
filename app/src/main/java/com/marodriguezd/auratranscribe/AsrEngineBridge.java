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

    static boolean wasNativeLoadedForTest() {
        return sNativeLoaded;
    }

    static void resetForTest(boolean loaded) {
        sNativeLoaded = loaded;
    }

    private static native boolean nativeUnloadIfIdle();

    private static native String nativeCorrectText(String text);
}
