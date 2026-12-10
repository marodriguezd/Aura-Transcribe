package com.marodriguezd.auratranscribe;

import android.util.Log;

final class NativeLibraries {
    private NativeLibraries() {
    }

    static void ensureAsrLoaded(String tag, boolean warn) {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                if (warn) {
                    Log.w(tag, "Failed to load native libraries", t);
                } else {
                    Log.e(tag, "Failed to load native libraries", t);
                }
            } catch (Throwable ignored) {}
        }
    }
}
