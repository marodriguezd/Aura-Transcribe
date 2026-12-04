package dev.notune.transcribe;

/**
 * Lazy-guarded JNI bridge for reclaiming the shared native ASR engine
 * ({@code libandroid_transcribe_app.so}) under background memory pressure.
 *
 * <p>Intentionally declares <strong>no</strong> {@code static {}} library-load
 * block: {@link App#onTrimMemory(int)} calls {@link #unloadIfIdle()} only after
 * an ASR surface has already loaded {@code libandroid_transcribe_app.so} and
 * recorded it via {@link #markNativeLoaded()}. When no ASR surface has run in
 * this process, {@link #unloadIfIdle()} is a strict no-op.</p>
 */
public final class AsrEngineBridge {

    private static volatile boolean sNativeLoaded = false;

    private AsrEngineBridge() {
    }

    /** Records that {@code libandroid_transcribe_app.so} is loaded in this process. */
    static void markNativeLoaded() {
        sNativeLoaded = true;
    }

    /**
     * Unloads the shared ASR engine if and only if no recording, streaming,
     * file-decode, or live-subtitle session is active and no load is in flight.
     * Never triggers library loading.
     *
     * @return {@code true} if an idle ASR engine was unloaded.
     */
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
