package dev.notune.transcribe;

import android.util.Log;

/**
 * Lazy-loaded JNI bridge to the isolated on-device LLM engine ({@code libaura_llm.so}).
 *
 * <p>Unlike the ASR surfaces, this class intentionally has <strong>no</strong> {@code static {}}
 * library-load block: {@code libaura_llm.so} is loaded on demand inside {@link #ensureLoaded()}
 * only when the user actually loads or probes the local LLM backend. Users who rely on offline
 * ASR alone or cloud post-processing pay zero startup or memory cost.
 *
 * <p>All inference and model-loading methods are synchronous and must be invoked from background
 * worker threads (never on the Android main thread).
 */
public final class LocalLlmBridge {
    private static final String TAG = "LocalLlmBridge";

    static final int DEFAULT_THREADS = 4;
    static final int MIN_THREADS = 1;
    static final int MAX_THREADS = 8;

    static final int DEFAULT_CONTEXT_SIZE = DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE;
    static final int MIN_CONTEXT_SIZE = 512;
    static final int MAX_CONTEXT_SIZE = 4096;

    static final int DEFAULT_MAX_TOKENS = 512;
    static final int MIN_MAX_TOKENS = 16;
    static final int MAX_MAX_TOKENS = 1024;

    interface LibraryLoader {
        void load(String name);
    }

    private static final LibraryLoader SYSTEM_LOADER = System::loadLibrary;
    private static volatile LibraryLoader sLoader = SYSTEM_LOADER;

    private static volatile boolean sLoadAttempted = false;
    private static volatile boolean sNativeLoaded = false;

    private LocalLlmBridge() {
    }

    /**
     * Lazily loads {@code libc++_shared.so} followed by {@code libaura_llm.so}.
     * Safe to call repeatedly; after the first attempt, subsequent calls return immediately.
     */
    private static boolean ensureLoaded() {
        if (sNativeLoaded) {
            return true;
        }
        if (sLoadAttempted) {
            return false;
        }
        synchronized (LocalLlmBridge.class) {
            if (sNativeLoaded) {
                return true;
            }
            if (sLoadAttempted) {
                return false;
            }
            sLoadAttempted = true;
            LibraryLoader loader = sLoader;
            try {
                loader.load("c++_shared");
            } catch (UnsatisfiedLinkError | SecurityException ignored) {
                // On some environments libc++_shared may already be loaded or absent (JVM tests).
            }
            try {
                loader.load("aura_llm");
                sNativeLoaded = true;
            } catch (UnsatisfiedLinkError | SecurityException e) {
                Log.w(TAG, "libaura_llm.so unavailable: " + e.getMessage());
                sNativeLoaded = false;
            }
            return sNativeLoaded;
        }
    }

    /** Returns {@code true} if {@code libaura_llm.so} can be loaded and invoked. */
    public static boolean isNativeAvailable() {
        return ensureLoaded();
    }

    /**
     * Loads a GGUF model from {@code modelPath} with clamped {@code threads} and
     * {@code contextSize}. Loading the same path and parameters when already loaded is a no-op.
     */
    public static boolean loadModel(String modelPath, int threads, int contextSize) {
        if (modelPath == null || modelPath.trim().isEmpty()) {
            return false;
        }
        if (!ensureLoaded()) {
            return false;
        }
        try {
            return nativeLoadModel(
                    modelPath.trim(),
                    clampThreads(threads),
                    clampContextSize(contextSize));
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "nativeLoadModel unavailable: " + e.getMessage());
            return false;
        }
    }

    /**
     * Generates post-processed text synchronously from the currently loaded model.
     *
     * @return sanitized generated text, or {@code null} on error, cancellation, or unavailable lib.
     */
    public static String generate(String systemPrompt, String userPrompt, int maxTokens) {
        if (userPrompt == null || userPrompt.isEmpty()) {
            return null;
        }
        if (!sNativeLoaded && !ensureLoaded()) {
            return null;
        }
        String safeSystem = systemPrompt != null ? systemPrompt : "";
        try {
            return nativeGenerate(safeSystem, userPrompt, clampMaxTokens(maxTokens));
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "nativeGenerate unavailable: " + e.getMessage());
            return null;
        }
    }

    /** Signals any in-flight generation to stop promptly. No-op if native lib is not loaded. */
    public static void cancel() {
        if (!sNativeLoaded) {
            return;
        }
        try {
            nativeCancel();
        } catch (UnsatisfiedLinkError ignored) {
            // Native library not bound.
        }
    }

    /** Unloads the active model immediately. No-op if native lib is not loaded. */
    public static void unload() {
        if (!sNativeLoaded) {
            return;
        }
        try {
            nativeUnload();
        } catch (UnsatisfiedLinkError ignored) {
            // Native library not bound.
        }
    }

    /**
     * Memory-pressure hook (e.g. {@link App#onTrimMemory(int)}): unloads the active model only if
     * {@code libaura_llm.so} was previously loaded, never triggering a library load.
     */
    public static void unloadIfLoaded() {
        if (!sNativeLoaded) {
            return;
        }
        unload();
    }

    /** Returns {@code true} if a model is currently loaded. Never triggers library loading. */
    public static boolean isModelLoaded() {
        if (!sNativeLoaded) {
            return false;
        }
        try {
            return nativeIsModelLoaded();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    static boolean isLibraryLoadedForTest() {
        return sNativeLoaded;
    }

    static boolean wasLoadAttemptedForTest() {
        return sLoadAttempted;
    }

    static synchronized void resetForTest(LibraryLoader loader) {
        sLoadAttempted = false;
        sNativeLoaded = false;
        sLoader = loader != null ? loader : SYSTEM_LOADER;
    }

    /** Clamps requested thread count to {@code 1..=8}, defaulting to {@code 4} when {@code <= 0}. */
    public static int clampThreads(int threads) {
        if (threads <= 0) {
            return DEFAULT_THREADS;
        }
        return Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads));
    }

    /** Clamps requested context window to {@code 512..=4096}, defaulting to {@code 1024} when {@code <= 0}. */
    public static int clampContextSize(int contextSize) {
        if (contextSize <= 0) {
            return DEFAULT_CONTEXT_SIZE;
        }
        return Math.max(MIN_CONTEXT_SIZE, Math.min(MAX_CONTEXT_SIZE, contextSize));
    }

    /** Clamps requested max generated tokens to {@code 16..=1024}, defaulting to {@code 512} when {@code <= 0}. */
    public static int clampMaxTokens(int maxTokens) {
        if (maxTokens <= 0) {
            return DEFAULT_MAX_TOKENS;
        }
        return Math.max(MIN_MAX_TOKENS, Math.min(MAX_MAX_TOKENS, maxTokens));
    }

    /**
     * Pure-Java mirror of native output sanitization: strips {@code <think>...</think>} blocks,
     * unclosed {@code <think>} tails, orphan leading {@code </think>} prefixes, surrounding
     * whitespace, and empty markdown code fences.
     */
    public static String sanitizeOutput(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String stripped = stripThinkBlocks(raw).trim();
        if (isEmptyCodeFence(stripped)) {
            return "";
        }
        return stripped;
    }

    private static String stripThinkBlocks(String input) {
        String lower = input.toLowerCase(java.util.Locale.ROOT);
        final String openTag = "<think>";
        final String closeTag = "</think>";

        if (!lower.contains(openTag) && !lower.contains(closeTag)) {
            return input;
        }

        StringBuilder out = new StringBuilder(input.length());
        int cursor = 0;

        int firstClose = lower.indexOf(closeTag);
        if (firstClose >= 0) {
            int firstOpen = lower.indexOf(openTag);
            if (firstOpen < 0 || firstClose < firstOpen) {
                cursor = firstClose + closeTag.length();
            }
        }

        while (cursor < input.length()) {
            int openIdx = lower.indexOf(openTag, cursor);
            if (openIdx >= 0) {
                out.append(input, cursor, openIdx);
                int afterOpen = openIdx + openTag.length();
                int closeIdx = lower.indexOf(closeTag, afterOpen);
                if (closeIdx >= 0) {
                    cursor = closeIdx + closeTag.length();
                } else {
                    break;
                }
            } else {
                out.append(input, cursor, input.length());
                break;
            }
        }
        return out.toString();
    }

    private static boolean isEmptyCodeFence(String trimmed) {
        if (!trimmed.startsWith("```") || !trimmed.endsWith("```") || trimmed.length() < 6) {
            return false;
        }
        String inner = trimmed.substring(3, trimmed.length() - 3);
        int newlineIdx = inner.indexOf('\n');
        if (newlineIdx >= 0) {
            String langLine = inner.substring(0, newlineIdx).trim();
            String body = inner.substring(newlineIdx + 1).trim();
            return !langLine.contains(" ") && body.isEmpty();
        }
        return inner.trim().isEmpty();
    }

    private static native boolean nativeLoadModel(String modelPath, int threads, int contextSize);

    private static native String nativeGenerate(String systemPrompt, String userPrompt, int maxTokens);

    private static native void nativeCancel();

    private static native void nativeUnload();

    private static native boolean nativeIsModelLoaded();
}
