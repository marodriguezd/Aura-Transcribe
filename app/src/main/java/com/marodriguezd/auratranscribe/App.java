package com.marodriguezd.auratranscribe;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.os.StrictMode;
import android.util.Log;

import com.google.android.material.color.DynamicColors;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class App extends Application {
    private static final String TAG = "App";
    private static final String LANGUAGE_FILE = MarkerStore.MODEL_LANGUAGE;
    private static final String DEVICE_LANGUAGE_FILE = MarkerStore.DEVICE_LANGUAGE;

    private static final ExecutorService MEMORY_TRIM_EXECUTOR =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "memory-trim");
                t.setDaemon(true);
                return t;
            });

    @Override
    public void onCreate() {
        super.onCreate();
        enableStrictModeInDebug();
        ThemePrefs.apply(this);
        LocalePrefs.apply(this);
        DynamicColors.applyToActivitiesIfAvailable(this);
        AudioDeviceManager.primeMicMode(this);

        // Queued from onCreate, before the bootstrap thread starts: the
        // migration itself runs asynchronously on SettingsManager's
        // single-threaded credential lane, and SettingsManager refreshes
        // its switch/provider caches when the migration completes, so an
        // early reader can never pin pre-migration values for the whole
        // process.
        try {
            SettingsManager.migrateIfNeeded(this);
        } catch (Exception t) {
            Log.e(TAG, "Post-processing migration failed", t);
        }

        new Thread(() -> {
            try {
                applyDeviceLanguageIfUnset();
            } catch (RuntimeException t) {
                Log.e(TAG, "First-run language bootstrap failed", t);
            }
        }, "app-bootstrap").start();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);

        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            MEMORY_TRIM_EXECUTOR.execute(() -> {
                if (!PostProcessor.hasInFlightLocalRequests()) LocalLlmBridge.unloadIfLoaded();
                if (!RustInputMethodService.isWindowVisible()) AsrEngineBridge.unloadIfIdle();
            });
        }
    }

    private void enableStrictModeInDebug() {
        if (!BuildConfig.DEBUG) return;
        try {
            StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build());
            StrictMode.VmPolicy.Builder vm = new StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedRegistrationObjects()
                    .detectActivityLeaks()
                    .penaltyLog();
            vm.detectFileUriExposure();
            StrictMode.setVmPolicy(vm.build());
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not enable StrictMode", e);
        }
    }

    private void applyDeviceLanguageIfUnset() {
        File f = new File(getFilesDir(), LANGUAGE_FILE);
        if (f.exists()) return;
        writeConfig(LANGUAGE_FILE, "auto");
        writeConfig(DEVICE_LANGUAGE_FILE, Locale.getDefault().toLanguageTag());
    }

    private void writeConfig(String name, String value) {
        MarkerFileHelper.writeString(this, name, value);
    }
}
