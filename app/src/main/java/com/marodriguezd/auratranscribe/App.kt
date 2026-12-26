package com.marodriguezd.auratranscribe

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.StrictMode
import android.util.Log
import com.google.android.material.color.DynamicColors
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        // Bench-only M5 probe (Residency front): the process-start
        // residency reading, control point (a) of the design file.
        ResidencyProbe.init(this)
        ResidencyProbe.log("process_start")
        enableStrictModeInDebug()
        ThemePrefs.apply(this)
        LocalePrefs.apply(this)
        DynamicColors.applyToActivitiesIfAvailable(this)
        AudioDeviceManager.primeMicMode(this)

        // Queued from onCreate, before the bootstrap thread starts: the
        // migration itself runs asynchronously on SettingsManager's
        // single-threaded credential lane, and SettingsManager refreshes
        // its switch/provider caches when the migration completes, so an
        // early reader can never pin pre-migration values for the whole
        // process.
        try {
            SettingsManager.migrateIfNeeded(this)
        } catch (t: Exception) {
            Log.e(TAG, "Post-processing migration failed", t)
        }

        Thread({
            try {
                // M4: a pre-migration install pointing at a Parakeet
                // model resolves to the Nano when it is installed.
                // Idempotent; only the active-model marker can change.
                ModelMigration.runIfNeeded(filesDir)
            } catch (t: RuntimeException) {
                Log.e(TAG, "Model migration failed", t)
            }
            try {
                applyDeviceLanguageIfUnset()
            } catch (t: RuntimeException) {
                Log.e(TAG, "First-run language bootstrap failed", t)
            }
        }, "app-bootstrap").start()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)

        // Bench-only M5 probe (Residency front, design §2.3.1): the
        // trim was silent on the Kotlin side; the pass needs the
        // level received and the post-unload residency reading.
        ResidencyProbe.log("trim_received", "level" to level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            MEMORY_TRIM_EXECUTOR.execute {
                val llmUnloaded = PostProcessor.unloadLocalIfIdle()
                var asrUnloaded = false
                if (!RustInputMethodService.isWindowVisible()) {
                    asrUnloaded = AsrEngineBridge.unloadIfIdle()
                }
                ResidencyProbe.log(
                    "after_trim_unload",
                    "llmUnloaded" to llmUnloaded,
                    "asrUnloaded" to asrUnloaded
                )
            }
        }
    }

    private fun enableStrictModeInDebug() {
        if (!BuildConfig.DEBUG) return
        try {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build()
            )
            val vm = StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
            vm.detectFileUriExposure()
            StrictMode.setVmPolicy(vm.build())
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not enable StrictMode", e)
        }
    }

    private fun applyDeviceLanguageIfUnset() {
        val f = File(filesDir, LANGUAGE_FILE)
        if (f.exists()) return
        // The guard file goes LAST (B21): it used to be written
        // first, so a process death between the two writes left
        // the guard in place and the device language unwritten
        // forever. In this order a death retries both writes next
        // launch (the device-language write is idempotent), and
        // the existence re-check right before the guard write
        // keeps a marker the user created in the meantime.
        writeConfig(DEVICE_LANGUAGE_FILE, Locale.getDefault().toLanguageTag())
        if (f.exists()) return
        writeConfig(LANGUAGE_FILE, "auto")
    }

    private fun writeConfig(name: String, value: String) {
        MarkerFileHelper.writeString(this, name, value)
    }

    companion object {
        private const val TAG = "App"
        private const val LANGUAGE_FILE = MarkerStore.MODEL_LANGUAGE
        private const val DEVICE_LANGUAGE_FILE = MarkerStore.DEVICE_LANGUAGE

        private val MEMORY_TRIM_EXECUTOR: ExecutorService =
            Executors.newSingleThreadExecutor { r ->
                val t = Thread(r, "memory-trim")
                t.isDaemon = true
                t
            }
    }
}
