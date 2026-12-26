package com.marodriguezd.auratranscribe

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.util.Log

/**
 * Bench-only residency probe (M5 measurement, Residency front):
 * one greppable log line per engine-lifecycle control point, carrying
 * this process's own PSS so the M5 device pass can read the
 * co-residency RAM table straight out of logcat (design file
 * `residencia-diseno-medicion.md` §2.3). Logging only — the probe
 * never changes any behaviour, and every call site is a place the
 * code already passes through.
 *
 * Line shape (logcat supplies the timestamp):
 * `residency: checkpoint=<label> pssKb=<n> amPssKb=<n> [key=value …]`
 * `pssKb` is [Debug.getPss]; `amPssKb` is the ActivityManager
 * contrast reading (`getProcessMemoryInfo` total PSS) the design
 * asks for, or -1 when no context was registered.
 *
 * Checkpoints emitted, mapped to the design's control points:
 *  - `process_start` — (a) process freshly started (App.onCreate).
 *  - `dictation_start` — a voice surface starts recording
 *    (`surface=bubble|ime|recognize`) or a file transcription starts
 *    (`surface=file`): the ASR preload is armed at surface init and
 *    re-ensured here, so a dictation with post-processing off reads
 *    state (b) off this line, and one with it on brackets the
 *    `llm_resident` line that follows.
 *  - `llm_resident` — the LiteRT-LM engine finished a fresh
 *    initialise (c); when a `dictation_start` precedes it in the
 *    same session, both engines are resident at this line (d).
 *    Extras: `backend=litert-cpu|litert-gpu`, `initMs`, `modelBytes`.
 *  - `llm_unloaded` — the LiteRT-LM engine was actually closed
 *    (any unload path: trim, idle timer, provider switch, model
 *    switch). The PSS after the close.
 *  - `trim_received` — `level=<n>`: App.onTrimMemory fired (§2.3.1).
 *  - `after_trim_unload` — (e) the trim executor finished its
 *    unloads. Extras: `llmUnloaded`, `asrUnloaded` (what each
 *    bridge answered).
 *  - `after_idle_unload` — (f) the idle-unload coordinator ran its
 *    unload (the keep-warm timer path, immediate included).
 */
object ResidencyProbe {

    private const val TAG = "ResidencyProbe"

    @Volatile
    private var appContext: Context? = null

    /** Registered once from [App.onCreate]; only used for the
     *  ActivityManager contrast reading. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun log(checkpoint: String, vararg extras: Pair<String, Any?>) {
        val line = StringBuilder("residency: checkpoint=")
            .append(checkpoint)
            .append(" pssKb=").append(Debug.getPss())
            .append(" amPssKb=").append(activityManagerPssKb())
        for ((key, value) in extras) {
            line.append(' ').append(key).append('=').append(value)
        }
        Log.i(TAG, line.toString())
    }

    private fun activityManagerPssKb(): Long {
        val context = appContext ?: return -1L
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return -1L
            val info = am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid()))
            if (info.isEmpty()) -1L else info[0].totalPss.toLong()
        } catch (ignored: Exception) {
            -1L
        }
    }
}
