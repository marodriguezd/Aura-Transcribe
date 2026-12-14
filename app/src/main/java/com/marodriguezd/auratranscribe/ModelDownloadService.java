package com.marodriguezd.auratranscribe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Downloads catalog models inside the app, in the app's only process,
 * as a {@code dataSync} foreground service (Miguel's decision,
 * 2026-12-10: downloads move in-app instead of sending the user to the
 * browser; recognition itself stays 100% on-device).
 *
 * <p>Two catalogs feed it: speech models ({@link ModelDownloadCatalog})
 * install into {@code filesDir()/models/} and LLM companions
 * ({@link LlmDownloadCatalog}) into {@code filesDir()/llm_models/} —
 * each exactly where the matching manual import puts them. One
 * download at a time. A file lands in a {@code .part} temp file, is
 * verified against its catalog's pinned SHA-256 and only then renamed
 * into place; a hash mismatch discards the file. A file already present
 * is never re-downloaded once it is proven against the pin (see
 * {@link VerifiedInstalls}: the install mark, or an on-demand hash);
 * name and size alone never count as verified. There is no
 * resume: an interrupted download restarts from zero, which the UI
 * states honestly. A {@code .part} file whose owning job died with
 * the process is swept when the next queue starts (see
 * {@link OrphanPartSweep}), so an interrupted download never leaks
 * its temp file invisibly.
 *
 * <p>The first-run chooser downloads through this same service via
 * {@link #startDownloadAndActivate}: a single speech-model job that,
 * on success, also writes the {@code active_model} marker, exactly as
 * the old first-run engine in {@code MainActivity} did after its own
 * verified download.
 *
 * <p>A <b>pack</b> ({@link ModelPacks}) is a queue of up to three jobs —
 * the speech model (two, for the dual-ASR Standard pack), then the
 * companion — run back to back under
 * the same progress notification. Only when every piece is in place
 * does the service activate the pack: the {@code active_model} marker
 * for the speech model, and the {@code pp_local_model} marker plus the
 * local-LLM provider for the companion. A failed or cancelled piece
 * aborts the queue and activates nothing.
 *
 * <p>Progress is published both as a notification (percentage + model,
 * with a Cancel action) and as a static {@link Snapshot} the screens
 * observe, so leaving a screen never kills the download.
 */
public class ModelDownloadService extends Service {
    private static final String TAG = "ModelDownloadService";

    public static final String ACTION_CANCEL =
            "com.marodriguezd.auratranscribe.CANCEL_MODEL_DOWNLOAD";
    private static final String EXTRA_KIND_1 = "kind_1";
    private static final String EXTRA_KEY_1 = "key_1";
    private static final String EXTRA_NAME_1 = "name_1";
    private static final String EXTRA_KIND_2 = "kind_2";
    private static final String EXTRA_KEY_2 = "key_2";
    private static final String EXTRA_NAME_2 = "name_2";
    private static final String EXTRA_KIND_3 = "kind_3";
    private static final String EXTRA_KEY_3 = "key_3";
    private static final String EXTRA_NAME_3 = "name_3";
    private static final String EXTRA_PACK_TITLE = "pack_title";
    private static final String EXTRA_ACTIVATE_ASR = "activate_asr";
    private static final String EXTRA_ACTIVATE_LLM = "activate_llm";

    private static final String CHANNEL_ID = "ModelDownloads";
    private static final int NOTIFICATION_ID = 30313;
    private static final long FREE_SPACE_MARGIN = 64L * 1024 * 1024;

    /** Which catalog (and destination directory) a download belongs to. */
    public enum Kind { ASR, LLM }

    public enum Status { IDLE, DOWNLOADING, VERIFYING, DONE, ERROR, CANCELLED }

    public enum Failure { NONE, NETWORK, CHECKSUM, SPACE, STORAGE }

    /** One resolved download: a catalog entry plus its display name. */
    private static final class Job {
        final Kind kind;
        final String key;
        final String fileName;
        final String url;
        final String sha256;
        final long sizeBytes;
        final String displayName;

        Job(Kind kind, String key, String fileName, String url, String sha256,
            long sizeBytes, String displayName) {
            this.kind = kind;
            this.key = key;
            this.fileName = fileName;
            this.url = url;
            this.sha256 = sha256;
            this.sizeBytes = sizeBytes;
            this.displayName = displayName;
        }
    }

    /** Immutable view of the current (or last) download, for the UI. */
    public static final class Snapshot {
        public final Status status;
        public final Failure failure;
        public final String modelKey;
        public final String displayName;
        /** Catalog of the current piece; null while idle. */
        public final Kind kind;
        /** Pack title when this download is a pack install, else null. */
        public final String packTitle;
        /** 0–100, or -1 while the total size is unknown. */
        public final int percent;

        Snapshot(Status status, Failure failure, String modelKey,
                 String displayName, Kind kind, String packTitle, int percent) {
            this.status = status;
            this.failure = failure;
            this.modelKey = modelKey;
            this.displayName = displayName;
            this.kind = kind;
            this.packTitle = packTitle;
            this.percent = percent;
        }

        static Snapshot idle() {
            return new Snapshot(Status.IDLE, Failure.NONE, null, null, null, null, -1);
        }

        public boolean isActive() {
            return status == Status.DOWNLOADING || status == Status.VERIFYING;
        }
    }

    public interface Listener {
        void onModelDownloadState(Snapshot snapshot);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS =
            new CopyOnWriteArrayList<>();
    private static volatile Snapshot current = Snapshot.idle();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static Snapshot snapshot() {
        return current;
    }

    public static void addListener(Listener listener) {
        if (listener != null) LISTENERS.addIfAbsent(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    private static void publish(Snapshot snapshot) {
        current = snapshot;
        MAIN.post(() -> {
            for (Listener listener : LISTENERS) {
                listener.onModelDownloadState(snapshot);
            }
        });
    }

    /** Starts (or refuses, when busy) the download of a catalog speech model. */
    public static void startDownload(Context context, String modelKey, String displayName) {
        Intent intent = new Intent(context, ModelDownloadService.class);
        putJob(intent, 1, Kind.ASR, modelKey, displayName);
        ContextCompat.startForegroundService(context, intent);
    }

    /**
     * Starts a single speech-model download that becomes the active
     * model on success: the first-run flow, where the downloaded model
     * is the one the engine must load right away. A plain
     * {@link #startDownload} never activates anything.
     */
    public static void startDownloadAndActivate(Context context, String modelKey,
                                                String displayName) {
        ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(modelKey);
        if (entry == null) return;
        Intent intent = new Intent(context, ModelDownloadService.class);
        putJob(intent, 1, Kind.ASR, modelKey, displayName);
        intent.putExtra(EXTRA_ACTIVATE_ASR, entry.fileName);
        ContextCompat.startForegroundService(context, intent);
    }

    /** Starts (or refuses, when busy) the download of a catalog companion LLM. */
    public static void startLlmDownload(Context context, String llmKey, String displayName) {
        Intent intent = new Intent(context, ModelDownloadService.class);
        putJob(intent, 1, Kind.LLM, llmKey, displayName);
        ContextCompat.startForegroundService(context, intent);
    }

    /**
     * Starts a pack install: the missing pieces download in order
     * (speech model, then companion; a null key skips that piece), and
     * on full success the pack is activated with the given file names.
     */
    public static void startPackDownload(Context context, String packTitle,
                                         String asrKey, String asrDisplayName,
                                         String llmKey, String llmDisplayName,
                                         String activateAsrFile, String activateLlmFile) {
        startPackDownload(context, packTitle, asrKey, asrDisplayName,
                null, null, llmKey, llmDisplayName, activateAsrFile, activateLlmFile);
    }

    /**
     * Dual-ASR form of {@link #startPackDownload}: the extra speech
     * piece (the Standard pack's bubble model) downloads between the
     * primary speech model and the companion. Activation still writes
     * only the primary speech model as {@code active_model}: the
     * engine holds one speech model at a time, and the primary is the
     * pack's streaming default.
     */
    public static void startPackDownload(Context context, String packTitle,
                                         String asrKey, String asrDisplayName,
                                         String extraAsrKey, String extraAsrDisplayName,
                                         String llmKey, String llmDisplayName,
                                         String activateAsrFile, String activateLlmFile) {
        Intent intent = new Intent(context, ModelDownloadService.class);
        int slot = 1;
        if (asrKey != null) putJob(intent, slot++, Kind.ASR, asrKey, asrDisplayName);
        if (extraAsrKey != null) {
            putJob(intent, slot++, Kind.ASR, extraAsrKey, extraAsrDisplayName);
        }
        if (llmKey != null) putJob(intent, slot, Kind.LLM, llmKey, llmDisplayName);
        intent.putExtra(EXTRA_PACK_TITLE, packTitle);
        intent.putExtra(EXTRA_ACTIVATE_ASR, activateAsrFile);
        intent.putExtra(EXTRA_ACTIVATE_LLM, activateLlmFile);
        ContextCompat.startForegroundService(context, intent);
    }

    private static void putJob(Intent intent, int slot, Kind kind, String key,
                               String displayName) {
        intent.putExtra(slot == 1 ? EXTRA_KIND_1 : slot == 2 ? EXTRA_KIND_2 : EXTRA_KIND_3,
                kind.name());
        intent.putExtra(slot == 1 ? EXTRA_KEY_1 : slot == 2 ? EXTRA_KEY_2 : EXTRA_KEY_3, key);
        intent.putExtra(slot == 1 ? EXTRA_NAME_1 : slot == 2 ? EXTRA_NAME_2 : EXTRA_NAME_3,
                displayName);
    }

    public static void cancelDownload(Context context) {
        if (!current.isActive()) return;
        Intent intent = new Intent(context, ModelDownloadService.class);
        intent.setAction(ACTION_CANCEL);
        context.startService(intent);
    }

    private volatile boolean cancelRequested;
    private volatile boolean destroyed;
    private volatile Call currentCall;
    private volatile Thread worker;
    private boolean channelCreated;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            requestCancel();
            if (!current.isActive()) stopSelf();
            return START_NOT_STICKY;
        }
        ArrayDeque<Job> jobs = new ArrayDeque<>();
        Job first = readJob(intent, 1);
        if (first != null) jobs.add(first);
        Job second = readJob(intent, 2);
        if (second != null) jobs.add(second);
        Job third = readJob(intent, 3);
        if (third != null) jobs.add(third);
        if (jobs.isEmpty() || current.isActive()) {
            // Unknown model, or one download at a time: a second start
            // while busy is ignored (the screen already told the user).
            if (jobs.isEmpty()) stopSelf();
            return START_NOT_STICKY;
        }
        String packTitle = intent != null ? intent.getStringExtra(EXTRA_PACK_TITLE) : null;
        String activateAsr = intent != null ? intent.getStringExtra(EXTRA_ACTIVATE_ASR) : null;
        String activateLlm = intent != null ? intent.getStringExtra(EXTRA_ACTIVATE_LLM) : null;

        cancelRequested = false;
        currentCall = null;
        Job head = jobs.peek();
        Snapshot initial = new Snapshot(
                Status.DOWNLOADING, Failure.NONE, head.key, head.displayName,
                head.kind, packTitle, 0);
        publish(initial);
        startForegroundWith(initial);
        worker = new Thread(
                () -> runQueue(jobs, packTitle, activateAsr, activateLlm),
                "model-download");
        worker.start();
        return START_NOT_STICKY;
    }

    private Job readJob(Intent intent, int slot) {
        if (intent == null) return null;
        String kindName = intent.getStringExtra(
                slot == 1 ? EXTRA_KIND_1 : slot == 2 ? EXTRA_KIND_2 : EXTRA_KIND_3);
        String key = intent.getStringExtra(
                slot == 1 ? EXTRA_KEY_1 : slot == 2 ? EXTRA_KEY_2 : EXTRA_KEY_3);
        String displayName = intent.getStringExtra(
                slot == 1 ? EXTRA_NAME_1 : slot == 2 ? EXTRA_NAME_2 : EXTRA_NAME_3);
        if (kindName == null || key == null) return null;
        Kind kind;
        try {
            kind = Kind.valueOf(kindName);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (kind == Kind.ASR) {
            ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(key);
            if (entry == null) return null;
            return new Job(kind, entry.key, entry.fileName, entry.url, entry.sha256,
                    entry.sizeBytes,
                    displayName != null && !displayName.isEmpty()
                            ? displayName : entry.fileName);
        }
        LlmDownloadCatalog.Entry entry = LlmDownloadCatalog.forKey(key);
        if (entry == null) return null;
        return new Job(kind, entry.key, entry.fileName, entry.url, entry.sha256,
                entry.sizeBytes,
                displayName != null && !displayName.isEmpty()
                        ? displayName : entry.displayName);
    }

    @Override
    public void onDestroy() {
        // The worker can outlive this instance (e.g. still hashing a
        // 2.5 GB file, where cancellation is only checked after the
        // hash): mark the instance destroyed so its finish() never
        // publishes, notifies or stopSelf()s over a newer instance.
        destroyed = true;
        requestCancel();
        super.onDestroy();
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        // API 35+ caps dataSync foreground services at 6 h per 24 h;
        // when the budget runs out the system calls this and crashes
        // the app unless the service stops itself here.
        Log.w(TAG, "Foreground service timeout triggered (type=" + fgsType
                + ", startId=" + startId + ")");
        requestCancel();
        stopSelf(startId);
    }

    private void requestCancel() {
        cancelRequested = true;
        Call call = currentCall;
        if (call != null) call.cancel();
    }

    private enum Outcome { DONE, ERROR, CANCELLED }

    private static final class JobResult {
        final Outcome outcome;
        final Failure failure;

        JobResult(Outcome outcome, Failure failure) {
            this.outcome = outcome;
            this.failure = failure;
        }
    }

    private File dirFor(Kind kind) {
        return kind == Kind.LLM
                ? new File(getFilesDir(), LocalLlmModelStore.LLM_MODELS_DIR)
                : new File(getFilesDir(), "models");
    }

    private void runQueue(ArrayDeque<Job> jobs, String packTitle,
                          String activateAsr, String activateLlm) {
        sweepOrphanParts(jobs);
        Job job;
        while ((job = jobs.poll()) != null) {
            boolean last = jobs.isEmpty();
            JobResult result = runJob(job, packTitle);
            if (result.outcome == Outcome.CANCELLED) {
                finish(new Snapshot(Status.CANCELLED, Failure.NONE,
                        job.key, job.displayName, job.kind, packTitle, -1));
                return;
            }
            if (result.outcome == Outcome.ERROR) {
                finish(new Snapshot(Status.ERROR, result.failure,
                        job.key, job.displayName, job.kind, packTitle, -1));
                return;
            }
            if (!last) {
                Job next = jobs.peek();
                publish(new Snapshot(Status.DOWNLOADING, Failure.NONE,
                        next.key, next.displayName, next.kind, packTitle, 0));
                notifyProgress(next.kind, packTitle, next.displayName, 0);
            }
        }
        if (activateAsr != null || activateLlm != null) {
            activatePack(activateAsr, activateLlm);
        }
        Job lastJob = lastCompleted;
        finish(new Snapshot(Status.DONE, Failure.NONE,
                lastJob != null ? lastJob.key : null,
                lastJob != null ? lastJob.displayName : packTitle,
                lastJob != null ? lastJob.kind : null, packTitle, 100));
    }

    /**
     * Deletes the {@code .part} files a dead process left in the two
     * model directories. Runs on the worker thread at the head of the
     * queue, before any job of this queue creates its temp file, and
     * the queue's own temp names are excluded — so the sweep can
     * never take the temp file of a download this process is running
     * or about to run. Any other {@code .part} present is orphaned by
     * construction: a new queue only starts while no download is
     * active, and an in-life job always deletes its own temp file.
     */
    private void sweepOrphanParts(ArrayDeque<Job> jobs) {
        Set<String> activePartNames = new HashSet<>();
        for (Job job : jobs) {
            activePartNames.add(job.fileName + OrphanPartSweep.PART_SUFFIX);
        }
        long reclaimed = OrphanPartSweep.sweep(dirFor(Kind.ASR), activePartNames)
                + OrphanPartSweep.sweep(dirFor(Kind.LLM), activePartNames);
        if (reclaimed > 0) {
            Log.i(TAG, "Swept orphaned download temp files, reclaimed "
                    + reclaimed + " bytes");
        }
    }

    private volatile Job lastCompleted;

    /**
     * Marks the pack's two pieces active and switches local
     * post-processing on; runs only on full success.
     */
    private void activatePack(String asrFile, String llmFile) {
        if (asrFile != null) {
            MarkerFileHelper.writeString(this, MarkerStore.ACTIVE_MODEL, asrFile);
        }
        if (llmFile != null) {
            new LocalLlmModelStore(getFilesDir()).setActiveModel(llmFile);
            SettingsManager settings = new SettingsManager(this);
            settings.setProviderId(SettingsManager.PROVIDER_LOCAL_LLM);
            // Selecting the companion and the local provider is not
            // enough on its own: post-processing also has to be
            // switched on, or the companion is never invoked and the
            // pack silently behaves like a plain model download.
            // ModelPacks promises a working pipeline, so turn it on.
            settings.setPostProcessEnabled(true);
        }
    }

    private JobResult runJob(Job job, String packTitle) {
        File dir = dirFor(job.kind);
        File dest = new File(dir, job.fileName);
        File tmp = new File(dir, job.fileName + ".part");
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return new JobResult(Outcome.ERROR, Failure.STORAGE);
            }
            if (dest.isFile() && dest.length() == job.sizeBytes
                    && VerifiedInstalls.ensureVerified(dest, job.sha256)) {
                // Already here and proven against the pinned hash —
                // the verified-install mark vouches for it, or the
                // hash was just checked on demand: never re-download.
                // A same-size file that fails the hash falls through
                // and is downloaded (and replaced) like any other.
                lastCompleted = job;
                return new JobResult(Outcome.DONE, Failure.NONE);
            }
            if (DeviceStorage.availableBytes(this, getFilesDir())
                    < job.sizeBytes + FREE_SPACE_MARGIN) {
                return new JobResult(Outcome.ERROR, Failure.SPACE);
            }
            if (tmp.exists()) tmp.delete();

            Failure failure = downloadToTemp(job, tmp, packTitle);
            if (cancelRequested) {
                deleteQuietly(tmp);
                return new JobResult(Outcome.CANCELLED, Failure.NONE);
            }
            if (failure != Failure.NONE) {
                deleteQuietly(tmp);
                return new JobResult(Outcome.ERROR, failure);
            }

            publish(new Snapshot(Status.VERIFYING, Failure.NONE,
                    job.key, job.displayName, job.kind, packTitle, 100));
            notifyProgress(job.kind, packTitle, job.displayName, -2);
            String actualHash = FileSha256.sha256Hex(tmp);
            if (cancelRequested) {
                deleteQuietly(tmp);
                return new JobResult(Outcome.CANCELLED, Failure.NONE);
            }
            if (!ModelDownloadCatalog.hashMatches(job.sha256, actualHash)) {
                deleteQuietly(tmp);
                return new JobResult(Outcome.ERROR, Failure.CHECKSUM);
            }
            if (!tmp.renameTo(dest)) {
                deleteQuietly(tmp);
                return new JobResult(Outcome.ERROR, Failure.STORAGE);
            }
            // The hash was verified just above: leave the mark that
            // lets later "is it installed?" checks trust this file
            // without hashing it again.
            VerifiedInstalls.writeMark(dest, job.sha256);
            lastCompleted = job;
            return new JobResult(Outcome.DONE, Failure.NONE);
        } catch (Exception e) {
            deleteQuietly(tmp);
            if (cancelRequested) {
                return new JobResult(Outcome.CANCELLED, Failure.NONE);
            }
            Log.e(TAG, "Model download failed", e);
            return new JobResult(Outcome.ERROR, Failure.NETWORK);
        } finally {
            currentCall = null;
        }
    }

    /** Streams the model into the temp file; NONE on success. */
    private Failure downloadToTemp(Job job, File tmp, String packTitle) {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder().url(job.url).build();
        Call call = client.newCall(request);
        currentCall = call;
        try (Response response = call.execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                Log.w(TAG, "Model download HTTP " + response.code());
                return Failure.NETWORK;
            }
            long totalBytes = response.body().contentLength();
            int[] lastPercent = {-1};
            try (InputStream in = response.body().byteStream()) {
                ModelImportHelper.ImportResult result = ModelImportHelper.copyToTemp(
                        in, tmp, totalBytes, ModelImportHelper.MAX_MODEL_SIZE_BYTES,
                        (copied, declared) -> {
                            int percent = ModelDownloadProgress.percent(copied, declared);
                            if (ModelDownloadProgress.shouldNotify(percent, lastPercent[0])) {
                                lastPercent[0] = percent;
                                publish(new Snapshot(Status.DOWNLOADING, Failure.NONE,
                                        job.key, job.displayName, job.kind, packTitle, percent));
                                notifyProgress(job.kind, packTitle, job.displayName, percent);
                            }
                        });
                if (cancelRequested) return Failure.NONE;
                return result.success ? Failure.NONE : Failure.NETWORK;
            }
        } catch (IOException e) {
            if (cancelRequested) return Failure.NONE;
            Log.e(TAG, "Model download stream failed", e);
            return Failure.NETWORK;
        } finally {
            currentCall = null;
        }
    }

    private void finish(Snapshot terminal) {
        // A worker that outlived its destroyed instance must not
        // publish its terminal state, post its final notification or
        // stopSelf() over the instance that replaced it.
        if (destroyed) return;
        publish(terminal);
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        notifyFinal(terminal);
        stopSelf();
    }

    // --- Notifications -------------------------------------------------

    private boolean notificationsAllowed() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(this,
                        android.Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
    }

    private NotificationManager notificationManager() {
        return (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private void ensureChannel() {
        if (channelCreated) return;
        NotificationManager manager = notificationManager();
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.model_download_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.model_download_channel_desc));
        manager.createNotificationChannel(channel);
        channelCreated = true;
    }

    private PendingIntent cancelPendingIntent() {
        Intent intent = new Intent(this, ModelDownloadService.class);
        intent.setAction(ACTION_CANCEL);
        return PendingIntent.getService(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent contentPendingIntent(Kind kind, String packTitle) {
        // A companion download belongs to the post-processing screen;
        // speech models and packs belong to the models screen. The
        // caller passes the job's own kind and pack title: reading
        // shared mutable state here raced with the next download.
        Class<?> target = kind == Kind.LLM && packTitle == null
                ? PostProcessSettingsActivity.class
                : ModelsActivity.class;
        Intent intent = new Intent(this, target);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** percent: 0–100 progress, -1 indeterminate, -2 verifying. */
    private Notification buildProgressNotification(Kind kind, String packTitle,
                                                   String displayName, int percent) {
        String text;
        if (percent == -2) {
            text = getString(R.string.model_download_verifying, displayName);
        } else if (percent >= 0) {
            text = getString(R.string.model_download_progress, displayName, percent);
        } else {
            text = getString(R.string.model_download_downloading, displayName);
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentPendingIntent(kind, packTitle))
                .addAction(0, getString(R.string.model_download_cancel), cancelPendingIntent());
        if (percent >= 0) {
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    private void startForegroundWith(Snapshot snapshot) {
        ensureChannel();
        Notification notification = buildProgressNotification(
                snapshot.kind, snapshot.packTitle, snapshot.displayName, snapshot.percent);
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    private void notifyProgress(Kind kind, String packTitle, String displayName, int percent) {
        if (!notificationsAllowed()) return;
        NotificationManager manager = notificationManager();
        if (manager == null) return;
        ensureChannel();
        manager.notify(NOTIFICATION_ID,
                buildProgressNotification(kind, packTitle, displayName, percent));
    }

    private void notifyFinal(Snapshot snapshot) {
        if (!notificationsAllowed()) return;
        NotificationManager manager = notificationManager();
        if (manager == null) return;
        ensureChannel();
        String text;
        int icon;
        switch (snapshot.status) {
            case DONE:
                text = snapshot.packTitle != null
                        ? getString(R.string.pack_installed, snapshot.packTitle)
                        : getString(R.string.model_download_done, snapshot.displayName);
                icon = android.R.drawable.stat_sys_download_done;
                break;
            case CANCELLED:
                text = getString(R.string.model_download_cancelled, snapshot.displayName);
                icon = android.R.drawable.stat_notify_error;
                break;
            case ERROR:
            default:
                text = snapshot.packTitle != null
                        && snapshot.failure != Failure.CHECKSUM
                        ? getString(R.string.pack_install_failed, snapshot.packTitle)
                        : getString(snapshot.failure == Failure.CHECKSUM
                                ? R.string.model_download_checksum_failed
                                : R.string.model_download_failed, snapshot.displayName);
                icon = android.R.drawable.stat_notify_error;
                break;
        }
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(contentPendingIntent(snapshot.kind, snapshot.packTitle))
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) file.delete();
    }
}
