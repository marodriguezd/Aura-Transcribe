package com.marodriguezd.auratranscribe

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.HashSet
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads catalog models inside the app, in the app's only process,
 * as a `dataSync` foreground service (Miguel's decision,
 * 2026-12-10: downloads move in-app instead of sending the user to the
 * browser; recognition itself stays 100% on-device).
 *
 * Two catalogs feed it: speech models ([ModelDownloadCatalog])
 * install into `filesDir()/models/` and LLM companions
 * ([LlmDownloadCatalog]) into `filesDir()/llm_models/` —
 * each exactly where the matching manual import puts them. One
 * download at a time. A file lands in a `.part` temp file, is
 * verified against its catalog's pinned SHA-256 and only then renamed
 * into place; a hash mismatch discards the file. A file already present
 * is never re-downloaded once it is proven against the pin (see
 * [VerifiedInstalls]: the install mark, or an on-demand hash);
 * name and size alone never count as verified. There is no
 * resume: an interrupted download restarts from zero, which the UI
 * states honestly. A `.part` file whose owning job died with
 * the process is swept when the next queue starts (see
 * [OrphanPartSweep]), so an interrupted download never leaks
 * its temp file invisibly.
 *
 * The first-run chooser downloads through this same service via
 * [startDownloadAndActivate]: a single speech-model job that,
 * on success, also writes the `active_model` marker, exactly as
 * the old first-run engine in `MainActivity` did after its own
 * verified download.
 *
 * A **pack** ([ModelPacks]) is a queue of up to three jobs —
 * the speech model (two, for the dual-ASR Standard pack), then the
 * companion — run back to back under
 * the same progress notification. Only when every piece is in place
 * does the service activate the pack: the `active_model` marker
 * for the speech model, and the `pp_local_model` marker plus the
 * local-LLM provider for the companion. A failed or cancelled piece
 * aborts the queue and activates nothing.
 *
 * Progress is published both as a notification (percentage + model,
 * with a Cancel action) and as a static [Snapshot] the screens
 * observe, so leaving a screen never kills the download.
 */
class ModelDownloadService : Service() {

    /** Which catalog (and destination directory) a download belongs to. */
    enum class Kind { ASR, LLM }

    enum class Status { IDLE, DOWNLOADING, VERIFYING, DONE, ERROR, CANCELLED }

    enum class Failure { NONE, NETWORK, CHECKSUM, SPACE, STORAGE }

    /** One resolved download: a catalog entry plus its display name. */
    private class Job(
        val kind: Kind,
        val key: String,
        val fileName: String,
        val url: String,
        val sha256: String,
        val sizeBytes: Long,
        val displayName: String,
    )

    /** Immutable view of the current (or last) download, for the UI. */
    class Snapshot(
        @JvmField val status: Status,
        @JvmField val failure: Failure,
        @JvmField val modelKey: String?,
        @JvmField val displayName: String?,
        /** Catalog of the current piece; null while idle. */
        @JvmField val kind: Kind?,
        /** Pack title when this download is a pack install, else null. */
        @JvmField val packTitle: String?,
        /** 0–100, or -1 while the total size is unknown. */
        @JvmField val percent: Int,
    ) {
        val isActive: Boolean
            get() = status == Status.DOWNLOADING || status == Status.VERIFYING

        companion object {
            @JvmStatic
            fun idle(): Snapshot {
                return Snapshot(Status.IDLE, Failure.NONE, null, null, null, null, -1)
            }
        }
    }

    fun interface Listener {
        fun onModelDownloadState(snapshot: Snapshot)
    }

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var destroyed = false

    @Volatile
    private var currentCall: okhttp3.Call? = null

    @Volatile
    private var worker: Thread? = null

    private var channelCreated = false

    @Volatile
    private var lastCompleted: Job? = null

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null && ACTION_CANCEL == intent.action) {
            requestCancel()
            if (!current.isActive) stopSelf()
            return START_NOT_STICKY
        }
        val jobs = ArrayDeque<Job>()
        val first = readJob(intent, 1)
        if (first != null) jobs.add(first)
        val second = readJob(intent, 2)
        if (second != null) jobs.add(second)
        val third = readJob(intent, 3)
        if (third != null) jobs.add(third)
        if (jobs.isEmpty() || current.isActive) {
            // Unknown model, or one download at a time: a second start
            // while busy is ignored (the screen already told the user).
            if (jobs.isEmpty()) stopSelf()
            return START_NOT_STICKY
        }
        val packTitle = intent?.getStringExtra(EXTRA_PACK_TITLE)
        val activateAsr = intent?.getStringExtra(EXTRA_ACTIVATE_ASR)
        val activateLlm = intent?.getStringExtra(EXTRA_ACTIVATE_LLM)

        cancelRequested = false
        currentCall = null
        val head = jobs.peek()!!
        val initial = Snapshot(
            Status.DOWNLOADING, Failure.NONE, head.key, head.displayName,
            head.kind, packTitle, 0
        )
        publish(initial)
        startForegroundWith(initial)
        worker = Thread(
            { runQueue(jobs, packTitle, activateAsr, activateLlm) },
            "model-download"
        )
        worker?.start()
        return START_NOT_STICKY
    }

    private fun readJob(intent: Intent?, slot: Int): Job? {
        if (intent == null) return null
        val kindName = intent.getStringExtra(
            if (slot == 1) EXTRA_KIND_1 else if (slot == 2) EXTRA_KIND_2 else EXTRA_KIND_3
        )
        val key = intent.getStringExtra(
            if (slot == 1) EXTRA_KEY_1 else if (slot == 2) EXTRA_KEY_2 else EXTRA_KEY_3
        )
        val displayName = intent.getStringExtra(
            if (slot == 1) EXTRA_NAME_1 else if (slot == 2) EXTRA_NAME_2 else EXTRA_NAME_3
        )
        if (kindName == null || key == null) return null
        val kind: Kind
        try {
            kind = Kind.valueOf(kindName)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (kind == Kind.ASR) {
            val entry = ModelDownloadCatalog.forKey(key) ?: return null
            return Job(
                kind, entry.key, entry.fileName, entry.url, entry.sha256,
                entry.sizeBytes,
                if (displayName != null && displayName.isNotEmpty()) {
                    displayName
                } else {
                    entry.fileName
                }
            )
        }
        val entry = LlmDownloadCatalog.forKey(key) ?: return null
        return Job(
            kind, entry.key, entry.fileName, entry.url, entry.sha256,
            entry.sizeBytes,
            if (displayName != null && displayName.isNotEmpty()) {
                displayName
            } else {
                entry.displayName
            }
        )
    }

    override fun onDestroy() {
        // The worker can outlive this instance (e.g. still hashing a
        // 2.5 GB file, where cancellation is only checked after the
        // hash): mark the instance destroyed so its finish() never
        // publishes, notifies or stopSelf()s over a newer instance.
        destroyed = true
        requestCancel()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // API 35+ caps dataSync foreground services at 6 h per 24 h;
        // when the budget runs out the system calls this and crashes
        // the app unless the service stops itself here.
        Log.w(
            TAG, "Foreground service timeout triggered (type=" + fgsType +
                ", startId=" + startId + ")"
        )
        requestCancel()
        stopSelf(startId)
    }

    private fun requestCancel() {
        cancelRequested = true
        val call = currentCall
        if (call != null) call.cancel()
    }

    private enum class Outcome { DONE, ERROR, CANCELLED }

    private class JobResult(val outcome: Outcome, val failure: Failure)

    private fun dirFor(kind: Kind): File {
        return if (kind == Kind.LLM) {
            File(filesDir, LocalLlmModelStore.LLM_MODELS_DIR)
        } else {
            File(filesDir, "models")
        }
    }

    private fun runQueue(
        jobs: ArrayDeque<Job>,
        packTitle: String?,
        activateAsr: String?,
        activateLlm: String?,
    ) {
        sweepOrphanParts(jobs)
        while (true) {
            val job = jobs.poll() ?: break
            val last = jobs.isEmpty()
            val result = runJob(job, packTitle)
            if (result.outcome == Outcome.CANCELLED) {
                finish(
                    Snapshot(
                        Status.CANCELLED, Failure.NONE,
                        job.key, job.displayName, job.kind, packTitle, -1
                    )
                )
                return
            }
            if (result.outcome == Outcome.ERROR) {
                finish(
                    Snapshot(
                        Status.ERROR, result.failure,
                        job.key, job.displayName, job.kind, packTitle, -1
                    )
                )
                return
            }
            if (!last) {
                val next = jobs.peek()!!
                publish(
                    Snapshot(
                        Status.DOWNLOADING, Failure.NONE,
                        next.key, next.displayName, next.kind, packTitle, 0
                    )
                )
                notifyProgress(next.kind, packTitle, next.displayName, 0)
            }
        }
        if (activateAsr != null || activateLlm != null) {
            activatePack(activateAsr, activateLlm)
        }
        val lastJob = lastCompleted
        finish(
            Snapshot(
                Status.DONE, Failure.NONE,
                if (lastJob != null) lastJob.key else null,
                if (lastJob != null) lastJob.displayName else packTitle,
                if (lastJob != null) lastJob.kind else null, packTitle, 100
            )
        )
    }

    /**
     * Deletes the `.part` files a dead process left in the two
     * model directories. Runs on the worker thread at the head of the
     * queue, before any job of this queue creates its temp file, and
     * the queue's own temp names are excluded — so the sweep can
     * never take the temp file of a download this process is running
     * or about to run. Any other `.part` present is orphaned by
     * construction: a new queue only starts while no download is
     * active, and an in-life job always deletes its own temp file.
     */
    private fun sweepOrphanParts(jobs: ArrayDeque<Job>) {
        val activePartNames = HashSet<String>()
        for (job in jobs) {
            activePartNames.add(job.fileName + OrphanPartSweep.PART_SUFFIX)
        }
        val reclaimed = OrphanPartSweep.sweep(dirFor(Kind.ASR), activePartNames) +
            OrphanPartSweep.sweep(dirFor(Kind.LLM), activePartNames)
        if (reclaimed > 0) {
            Log.i(
                TAG, "Swept orphaned download temp files, reclaimed " +
                    reclaimed + " bytes"
            )
        }
    }

    /**
     * Marks the pack's two pieces active and switches local
     * post-processing on; runs only on full success.
     */
    private fun activatePack(asrFile: String?, llmFile: String?) {
        if (asrFile != null) {
            MarkerFileHelper.writeString(this, MarkerStore.ACTIVE_MODEL, asrFile)
        }
        if (llmFile != null) {
            LocalLlmModelStore(filesDir).setActiveModel(llmFile)
            val settings = SettingsManager(this)
            settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM)
            // Selecting the companion and the local provider is not
            // enough on its own: post-processing also has to be
            // switched on, or the companion is never invoked and the
            // pack silently behaves like a plain model download.
            // ModelPacks promises a working pipeline, so turn it on.
            settings.setPostProcessEnabled(true)
        }
    }

    private fun runJob(job: Job, packTitle: String?): JobResult {
        val dir = dirFor(job.kind)
        val dest = File(dir, job.fileName)
        val tmp = File(dir, job.fileName + ".part")
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return JobResult(Outcome.ERROR, Failure.STORAGE)
            }
            if (dest.isFile && dest.length() == job.sizeBytes &&
                VerifiedInstalls.ensureVerified(dest, job.sha256)
            ) {
                // Already here and proven against the pinned hash —
                // the verified-install mark vouches for it, or the
                // hash was just checked on demand: never re-download.
                // A same-size file that fails the hash falls through
                // and is downloaded (and replaced) like any other.
                lastCompleted = job
                return JobResult(Outcome.DONE, Failure.NONE)
            }
            if (DeviceStorage.availableBytes(this, filesDir) <
                job.sizeBytes + FREE_SPACE_MARGIN
            ) {
                return JobResult(Outcome.ERROR, Failure.SPACE)
            }
            if (tmp.exists()) tmp.delete()

            val failure = downloadToTemp(job, tmp, packTitle)
            if (cancelRequested) {
                deleteQuietly(tmp)
                return JobResult(Outcome.CANCELLED, Failure.NONE)
            }
            if (failure != Failure.NONE) {
                deleteQuietly(tmp)
                return JobResult(Outcome.ERROR, failure)
            }

            publish(
                Snapshot(
                    Status.VERIFYING, Failure.NONE,
                    job.key, job.displayName, job.kind, packTitle, 100
                )
            )
            notifyProgress(job.kind, packTitle, job.displayName, -2)
            val actualHash = FileSha256.sha256Hex(tmp)
            if (cancelRequested) {
                deleteQuietly(tmp)
                return JobResult(Outcome.CANCELLED, Failure.NONE)
            }
            if (!ModelDownloadCatalog.hashMatches(job.sha256, actualHash)) {
                deleteQuietly(tmp)
                return JobResult(Outcome.ERROR, Failure.CHECKSUM)
            }
            if (!tmp.renameTo(dest)) {
                deleteQuietly(tmp)
                return JobResult(Outcome.ERROR, Failure.STORAGE)
            }
            // The hash was verified just above: leave the mark that
            // lets later "is it installed?" checks trust this file
            // without hashing it again.
            VerifiedInstalls.writeMark(dest, job.sha256)
            lastCompleted = job
            return JobResult(Outcome.DONE, Failure.NONE)
        } catch (e: Exception) {
            deleteQuietly(tmp)
            if (cancelRequested) {
                return JobResult(Outcome.CANCELLED, Failure.NONE)
            }
            Log.e(TAG, "Model download failed", e)
            return JobResult(Outcome.ERROR, Failure.NETWORK)
        } finally {
            currentCall = null
        }
    }

    /** Streams the model into the temp file; NONE on success. */
    private fun downloadToTemp(job: Job, tmp: File, packTitle: String?): Failure {
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(job.url).build()
        val call = client.newCall(request)
        currentCall = call
        try {
            call.execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) {
                    Log.w(TAG, "Model download HTTP " + response.code)
                    return Failure.NETWORK
                }
                val totalBytes = body.contentLength()
                var lastPercent = -1
                body.byteStream().use { input ->
                    val result = ModelImportHelper.copyToTemp(
                        input, tmp, totalBytes, ModelImportHelper.MAX_MODEL_SIZE_BYTES
                    ) { copied, declared ->
                        val percent = ModelDownloadProgress.percent(copied, declared)
                        if (ModelDownloadProgress.shouldNotify(percent, lastPercent)) {
                            lastPercent = percent
                            publish(
                                Snapshot(
                                    Status.DOWNLOADING, Failure.NONE,
                                    job.key, job.displayName, job.kind, packTitle, percent
                                )
                            )
                            notifyProgress(job.kind, packTitle, job.displayName, percent)
                        }
                    }
                    if (cancelRequested) return Failure.NONE
                    return if (result.success) Failure.NONE else Failure.NETWORK
                }
            }
        } catch (e: IOException) {
            if (cancelRequested) return Failure.NONE
            Log.e(TAG, "Model download stream failed", e)
            return Failure.NETWORK
        } finally {
            currentCall = null
        }
    }

    private fun finish(terminal: Snapshot) {
        // A worker that outlived its destroyed instance must not
        // publish its terminal state, post its final notification or
        // stopSelf() over the instance that replaced it.
        if (destroyed) return
        publish(terminal)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        notifyFinal(terminal)
        stopSelf()
    }

    // --- Notifications -------------------------------------------------

    private fun notificationsAllowed(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun notificationManager(): NotificationManager? {
        return getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    }

    private fun ensureChannel() {
        if (channelCreated) return
        val manager = notificationManager() ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.model_download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        channel.description = getString(R.string.model_download_channel_desc)
        manager.createNotificationChannel(channel)
        channelCreated = true
    }

    private fun cancelPendingIntent(): PendingIntent {
        val intent = Intent(this, ModelDownloadService::class.java)
        intent.action = ACTION_CANCEL
        return PendingIntent.getService(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun contentPendingIntent(kind: Kind?, packTitle: String?): PendingIntent {
        // A companion download belongs to the post-processing screen;
        // speech models and packs belong to the models screen. The
        // caller passes the job's own kind and pack title: reading
        // shared mutable state here raced with the next download.
        val target: Class<*> = if (kind == Kind.LLM && packTitle == null) {
            PostProcessSettingsActivity::class.java
        } else {
            ModelsActivity::class.java
        }
        val intent = Intent(this, target)
        intent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** percent: 0–100 progress, -1 indeterminate, -2 verifying. */
    private fun buildProgressNotification(
        kind: Kind?,
        packTitle: String?,
        displayName: String?,
        percent: Int,
    ): Notification {
        val text: String
        if (percent == -2) {
            text = getString(R.string.model_download_verifying, displayName)
        } else if (percent >= 0) {
            text = getString(R.string.model_download_progress, displayName, percent)
        } else {
            text = getString(R.string.model_download_downloading, displayName)
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent(kind, packTitle))
            .addAction(0, getString(R.string.model_download_cancel), cancelPendingIntent())
        if (percent >= 0) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun startForegroundWith(snapshot: Snapshot) {
        ensureChannel()
        val notification = buildProgressNotification(
            snapshot.kind, snapshot.packTitle, snapshot.displayName, snapshot.percent
        )
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun notifyProgress(kind: Kind?, packTitle: String?, displayName: String?, percent: Int) {
        if (!notificationsAllowed()) return
        val manager = notificationManager() ?: return
        ensureChannel()
        manager.notify(
            NOTIFICATION_ID,
            buildProgressNotification(kind, packTitle, displayName, percent)
        )
    }

    private fun notifyFinal(snapshot: Snapshot) {
        if (!notificationsAllowed()) return
        val manager = notificationManager() ?: return
        ensureChannel()
        val text: String
        val icon: Int
        when (snapshot.status) {
            Status.DONE -> {
                text = if (snapshot.packTitle != null) {
                    getString(R.string.pack_installed, snapshot.packTitle)
                } else {
                    getString(R.string.model_download_done, snapshot.displayName)
                }
                icon = android.R.drawable.stat_sys_download_done
            }
            Status.CANCELLED -> {
                text = getString(R.string.model_download_cancelled, snapshot.displayName)
                icon = android.R.drawable.stat_notify_error
            }
            else -> {
                text = if (snapshot.packTitle != null &&
                    snapshot.failure != Failure.CHECKSUM
                ) {
                    getString(R.string.pack_install_failed, snapshot.packTitle)
                } else {
                    getString(
                        if (snapshot.failure == Failure.CHECKSUM) {
                            R.string.model_download_checksum_failed
                        } else {
                            R.string.model_download_failed
                        },
                        snapshot.displayName
                    )
                }
                icon = android.R.drawable.stat_notify_error
            }
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent(snapshot.kind, snapshot.packTitle))
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val TAG = "ModelDownloadService"

        const val ACTION_CANCEL: String =
            "com.marodriguezd.auratranscribe.CANCEL_MODEL_DOWNLOAD"
        private const val EXTRA_KIND_1 = "kind_1"
        private const val EXTRA_KEY_1 = "key_1"
        private const val EXTRA_NAME_1 = "name_1"
        private const val EXTRA_KIND_2 = "kind_2"
        private const val EXTRA_KEY_2 = "key_2"
        private const val EXTRA_NAME_2 = "name_2"
        private const val EXTRA_KIND_3 = "kind_3"
        private const val EXTRA_KEY_3 = "key_3"
        private const val EXTRA_NAME_3 = "name_3"
        private const val EXTRA_PACK_TITLE = "pack_title"
        private const val EXTRA_ACTIVATE_ASR = "activate_asr"
        private const val EXTRA_ACTIVATE_LLM = "activate_llm"

        private const val CHANNEL_ID = "ModelDownloads"
        private const val NOTIFICATION_ID = 30313
        private const val FREE_SPACE_MARGIN = 64L * 1024 * 1024

        private val LISTENERS = CopyOnWriteArrayList<Listener>()

        @Volatile
        private var current: Snapshot = Snapshot.idle()

        private val MAIN = Handler(Looper.getMainLooper())

        @JvmStatic
        fun snapshot(): Snapshot {
            return current
        }

        @JvmStatic
        fun addListener(listener: Listener?) {
            if (listener != null) LISTENERS.addIfAbsent(listener)
        }

        @JvmStatic
        fun removeListener(listener: Listener?) {
            LISTENERS.remove(listener)
        }

        private fun publish(snapshot: Snapshot) {
            current = snapshot
            MAIN.post {
                for (listener in LISTENERS) {
                    listener.onModelDownloadState(snapshot)
                }
            }
        }

        /** Starts (or refuses, when busy) the download of a catalog speech model. */
        @JvmStatic
        fun startDownload(context: Context, modelKey: String?, displayName: String?) {
            val intent = Intent(context, ModelDownloadService::class.java)
            putJob(intent, 1, Kind.ASR, modelKey, displayName)
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Starts a single speech-model download that becomes the active
         * model on success: the first-run flow, where the downloaded model
         * is the one the engine must load right away. A plain
         * [startDownload] never activates anything.
         */
        @JvmStatic
        fun startDownloadAndActivate(context: Context, modelKey: String?, displayName: String?) {
            val entry = ModelDownloadCatalog.forKey(modelKey) ?: return
            val intent = Intent(context, ModelDownloadService::class.java)
            putJob(intent, 1, Kind.ASR, modelKey, displayName)
            intent.putExtra(EXTRA_ACTIVATE_ASR, entry.fileName)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Starts (or refuses, when busy) the download of a catalog companion LLM. */
        @JvmStatic
        fun startLlmDownload(context: Context, llmKey: String?, displayName: String?) {
            val intent = Intent(context, ModelDownloadService::class.java)
            putJob(intent, 1, Kind.LLM, llmKey, displayName)
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Starts a pack install: the missing pieces download in order
         * (speech model, then companion; a null key skips that piece), and
         * on full success the pack is activated with the given file names.
         */
        @JvmStatic
        fun startPackDownload(
            context: Context, packTitle: String?,
            asrKey: String?, asrDisplayName: String?,
            llmKey: String?, llmDisplayName: String?,
            activateAsrFile: String?, activateLlmFile: String?,
        ) {
            startPackDownload(
                context, packTitle, asrKey, asrDisplayName,
                null, null, llmKey, llmDisplayName, activateAsrFile, activateLlmFile
            )
        }

        /**
         * Dual-ASR form of [startPackDownload]: the extra speech
         * piece (the Standard pack's bubble model) downloads between the
         * primary speech model and the companion. Activation still writes
         * only the primary speech model as `active_model`: the
         * engine holds one speech model at a time, and the primary is the
         * pack's streaming default.
         */
        @JvmStatic
        fun startPackDownload(
            context: Context, packTitle: String?,
            asrKey: String?, asrDisplayName: String?,
            extraAsrKey: String?, extraAsrDisplayName: String?,
            llmKey: String?, llmDisplayName: String?,
            activateAsrFile: String?, activateLlmFile: String?,
        ) {
            val intent = Intent(context, ModelDownloadService::class.java)
            var slot = 1
            if (asrKey != null) putJob(intent, slot++, Kind.ASR, asrKey, asrDisplayName)
            if (extraAsrKey != null) {
                putJob(intent, slot++, Kind.ASR, extraAsrKey, extraAsrDisplayName)
            }
            if (llmKey != null) putJob(intent, slot, Kind.LLM, llmKey, llmDisplayName)
            intent.putExtra(EXTRA_PACK_TITLE, packTitle)
            intent.putExtra(EXTRA_ACTIVATE_ASR, activateAsrFile)
            intent.putExtra(EXTRA_ACTIVATE_LLM, activateLlmFile)
            ContextCompat.startForegroundService(context, intent)
        }

        private fun putJob(
            intent: Intent,
            slot: Int,
            kind: Kind,
            key: String?,
            displayName: String?,
        ) {
            intent.putExtra(
                if (slot == 1) EXTRA_KIND_1 else if (slot == 2) EXTRA_KIND_2 else EXTRA_KIND_3,
                kind.name
            )
            intent.putExtra(
                if (slot == 1) EXTRA_KEY_1 else if (slot == 2) EXTRA_KEY_2 else EXTRA_KEY_3, key
            )
            intent.putExtra(
                if (slot == 1) EXTRA_NAME_1 else if (slot == 2) EXTRA_NAME_2 else EXTRA_NAME_3,
                displayName
            )
        }

        @JvmStatic
        fun cancelDownload(context: Context) {
            if (!current.isActive) return
            val intent = Intent(context, ModelDownloadService::class.java)
            intent.action = ACTION_CANCEL
            context.startService(intent)
        }

        private fun deleteQuietly(file: File?) {
            if (file != null && file.exists()) file.delete()
        }
    }
}
