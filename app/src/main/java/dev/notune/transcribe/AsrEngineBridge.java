package dev.notune.transcribe;

public final class AsrEngineBridge {
    private static volatile boolean sNativeLoaded = false;

    private AsrEngineBridge() {
    }

    static void markNativeLoaded() {
        sNativeLoaded = true;
    }

    public static boolean unloadIfIdle() {
        if (!sNativeLoaded) {
            return false;
        }
        try {
            return nativeUnloadIfIdle();
        } catch (UnsatisfiedLinkError ignored) {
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
}
