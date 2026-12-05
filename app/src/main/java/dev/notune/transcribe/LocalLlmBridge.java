package dev.notune.transcribe;

import android.util.Log;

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

    public static boolean isNativeAvailable() {
        return ensureLoaded();
    }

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

    public static void cancel() {
        if (!sNativeLoaded) {
            return;
        }
        try {
            nativeCancel();
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    public static void unload() {
        if (!sNativeLoaded) {
            return;
        }
        try {
            nativeUnload();
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    public static void unloadIfLoaded() {
        if (!sNativeLoaded) {
            return;
        }
        unload();
    }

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

    public static int clampThreads(int threads) {
        if (threads <= 0) {
            return DEFAULT_THREADS;
        }
        return Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads));
    }

    public static int clampContextSize(int contextSize) {
        if (contextSize <= 0) {
            return DEFAULT_CONTEXT_SIZE;
        }
        return Math.max(MIN_CONTEXT_SIZE, Math.min(MAX_CONTEXT_SIZE, contextSize));
    }

    public static int clampMaxTokens(int maxTokens) {
        if (maxTokens <= 0) {
            return DEFAULT_MAX_TOKENS;
        }
        return Math.max(MIN_MAX_TOKENS, Math.min(MAX_MAX_TOKENS, maxTokens));
    }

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
