package com.marodriguezd.auratranscribe

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * The one shared asynchronous path for marker/config file I/O. Marker
 * reads and writes used to run under three different rules (an executor
 * in `SettingsManager`, a raw thread per write in `MainActivity`, the UI
 * thread with `fsync` in `ModelsActivity`); everything that is not
 * already on a dedicated lane of its own (credentials, overlay position)
 * goes through this single-thread executor instead, so writes stay
 * ordered and no screen does disk I/O on the main thread. Callbacks are
 * delivered on the main thread.
 */
object MarkerIo {
    private val EXECUTOR: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            val thread = Thread(runnable, "marker-io")
            thread.isDaemon = true
            thread
        }
    private val MAIN = Handler(Looper.getMainLooper())

    /** The shared lane, for compound jobs (snapshots, listings). */
    @JvmStatic
    fun executor(): ExecutorService {
        return EXECUTOR
    }

    @JvmStatic
    fun readStringAsync(
        context: Context,
        name: String?,
        defaultValue: String?,
        onMain: Consumer<String>?
    ) {
        val app = context.applicationContext
        EXECUTOR.execute {
            val value = MarkerFileHelper.readString(app, name, defaultValue)
            if (onMain != null) MAIN.post { @Suppress("UNCHECKED_CAST") val deliver = onMain as Consumer<String?>; deliver.accept(value) }
        }
    }

    @JvmStatic
    fun writeStringAsync(context: Context, name: String?, value: String?) {
        writeStringAsync(context, name, value, null)
    }

    /** The completion receives the write's outcome (tanda C
     *  B16): until now it ran identically on success and failure,
     *  so a caller refreshing state after the write affirmed data
     *  the disk might not hold. */
    @JvmStatic
    fun writeStringAsync(context: Context, name: String?, value: String?, onMainDone: ((Boolean) -> Unit)?) {
        val app = context.applicationContext
        EXECUTOR.execute {
            val written = MarkerFileHelper.writeString(app, name, value)
            if (onMainDone != null) MAIN.post { onMainDone(written) }
        }
    }

    @JvmStatic
    fun setExistsAsync(context: Context, name: String?, present: Boolean) {
        val app = context.applicationContext
        EXECUTOR.execute { MarkerFileHelper.setExists(app, name, present) }
    }
}
