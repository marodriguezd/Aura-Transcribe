package dev.notune.transcribe;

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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Downloads one catalog speech model inside the app, in the app's only
 * process, as a {@code dataSync} foreground service (Miguel's decision,
 * 2026-12-10: downloads move in-app instead of sending the user to the
 * browser; recognition itself stays 100% on-device).
 *
 * <p>One download at a time. The file lands in a {@code .part} temp file
 * next to the manual-import destination, is verified against the
 * catalog's pinned SHA-256 ({@link ModelDownloadCatalog}) and only then
 * renamed into {@code filesDir()/models/}, where the model list picks it
 * up exactly like a manual import. A hash mismatch discards the file.
 * There is no resume: an interrupted download restarts from zero, which
 * the UI states honestly.
 *
 * <p>Progress is published both as a notification (percentage + model,
 * with a Cancel action) and as a static {@link Snapshot} the models
 * screen observes, so leaving the screen never kills the download.
 */
public class ModelDownloadService extends Service {
    private static final String TAG = "ModelDownloadService";

    public static final String ACTION_CANCEL =
            "dev.notune.transcribe.CANCEL_MODEL_DOWNLOAD";
    private static final String EXTRA_MODEL_KEY = "model_key";
    private static final String EXTRA_DISPLAY_NAME = "display_name";

    private static final String CHANNEL_ID = "ModelDownloads";
    private static final int NOTIFICATION_ID = 30313;
    private static final long FREE_SPACE_MARGIN = 64L * 1024 * 1024;

    public enum Status { IDLE, DOWNLOADING, VERIFYING, DONE, ERROR, CANCELLED }

    public enum Failure { NONE, NETWORK, CHECKSUM, SPACE, STORAGE }

    /** Immutable view of the current (or last) download, for the UI. */
    public static final class Snapshot {
        public final Status status;
        public final Failure failure;
        public final String modelKey;
        public final String displayName;
        /** 0–100, or -1 while the total size is unknown. */
        public final int percent;

        Snapshot(Status status, Failure failure, String modelKey,
                 String displayName, int percent) {
            this.status = status;
            this.failure = failure;
            this.modelKey = modelKey;
            this.displayName = displayName;
            this.percent = percent;
        }

        static Snapshot idle() {
            return new Snapshot(Status.IDLE, Failure.NONE, null, null, -1);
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

    /** Starts (or refuses, when busy) the download of a catalog model. */
    public static void startDownload(Context context, String modelKey, String displayName) {
        Intent intent = new Intent(context, ModelDownloadService.class);
        intent.putExtra(EXTRA_MODEL_KEY, modelKey);
        intent.putExtra(EXTRA_DISPLAY_NAME, displayName);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void cancelDownload(Context context) {
        if (!current.isActive()) return;
        Intent intent = new Intent(context, ModelDownloadService.class);
        intent.setAction(ACTION_CANCEL);
        context.startService(intent);
    }

    private volatile boolean cancelRequested;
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
        String key = intent != null ? intent.getStringExtra(EXTRA_MODEL_KEY) : null;
        String displayName = intent != null
                ? intent.getStringExtra(EXTRA_DISPLAY_NAME) : null;
        ModelDownloadCatalog.Entry entry = ModelDownloadCatalog.forKey(key);
        if (entry == null || current.isActive()) {
            // Unknown model, or one download at a time: a second start
            // while busy is ignored (the screen already told the user).
            if (entry == null) stopSelf();
            return START_NOT_STICKY;
        }
        if (displayName == null || displayName.isEmpty()) displayName = entry.fileName;

        cancelRequested = false;
        currentCall = null;
        Snapshot initial = new Snapshot(
                Status.DOWNLOADING, Failure.NONE, entry.key, displayName, 0);
        publish(initial);
        startForegroundWith(initial);
        final ModelDownloadCatalog.Entry toDownload = entry;
        final String name = displayName;
        worker = new Thread(() -> runDownload(toDownload, name), "model-download");
        worker.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        requestCancel();
        super.onDestroy();
    }

    private void requestCancel() {
        cancelRequested = true;
        Call call = currentCall;
        if (call != null) call.cancel();
    }

    private void runDownload(ModelDownloadCatalog.Entry entry, String displayName) {
        File modelsDir = new File(getFilesDir(), "models");
        File dest = new File(modelsDir, entry.fileName);
        File tmp = new File(modelsDir, entry.fileName + ".part");
        try {
            if (!modelsDir.exists() && !modelsDir.mkdirs()) {
                finish(new Snapshot(Status.ERROR, Failure.STORAGE,
                        entry.key, displayName, -1));
                return;
            }
            if (DeviceStorage.availableBytes(this, getFilesDir())
                    < entry.sizeBytes + FREE_SPACE_MARGIN) {
                finish(new Snapshot(Status.ERROR, Failure.SPACE,
                        entry.key, displayName, -1));
                return;
            }
            if (tmp.exists()) tmp.delete();

            Failure failure = downloadToTemp(entry, tmp, displayName);
            if (cancelRequested) {
                deleteQuietly(tmp);
                finish(new Snapshot(Status.CANCELLED, Failure.NONE,
                        entry.key, displayName, -1));
                return;
            }
            if (failure != Failure.NONE) {
                deleteQuietly(tmp);
                finish(new Snapshot(Status.ERROR, failure,
                        entry.key, displayName, -1));
                return;
            }

            publish(new Snapshot(Status.VERIFYING, Failure.NONE,
                    entry.key, displayName, 100));
            notifyProgress(entry, displayName, -2);
            String actualHash = FileSha256.sha256Hex(tmp);
            if (cancelRequested) {
                deleteQuietly(tmp);
                finish(new Snapshot(Status.CANCELLED, Failure.NONE,
                        entry.key, displayName, -1));
                return;
            }
            if (!ModelDownloadCatalog.hashMatches(entry.sha256, actualHash)) {
                deleteQuietly(tmp);
                finish(new Snapshot(Status.ERROR, Failure.CHECKSUM,
                        entry.key, displayName, -1));
                return;
            }
            if (!tmp.renameTo(dest)) {
                deleteQuietly(tmp);
                finish(new Snapshot(Status.ERROR, Failure.STORAGE,
                        entry.key, displayName, -1));
                return;
            }
            finish(new Snapshot(Status.DONE, Failure.NONE,
                    entry.key, displayName, 100));
        } catch (Exception e) {
            deleteQuietly(tmp);
            if (cancelRequested) {
                finish(new Snapshot(Status.CANCELLED, Failure.NONE,
                        entry.key, displayName, -1));
            } else {
                Log.e(TAG, "Model download failed", e);
                finish(new Snapshot(Status.ERROR, Failure.NETWORK,
                        entry.key, displayName, -1));
            }
        } finally {
            currentCall = null;
            worker = null;
        }
    }

    /** Streams the model into the temp file; NONE on success. */
    private Failure downloadToTemp(ModelDownloadCatalog.Entry entry, File tmp,
                                   String displayName) {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder().url(entry.url).build();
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
                                        entry.key, displayName, percent));
                                notifyProgress(entry, displayName, percent);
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

    private PendingIntent contentPendingIntent() {
        Intent intent = new Intent(this, ModelsActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** percent: 0–100 progress, -1 indeterminate, -2 verifying. */
    private Notification buildProgressNotification(String displayName, int percent) {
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
                .setContentIntent(contentPendingIntent())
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
        Notification notification =
                buildProgressNotification(snapshot.displayName, snapshot.percent);
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    private void notifyProgress(ModelDownloadCatalog.Entry entry,
                                String displayName, int percent) {
        if (!notificationsAllowed()) return;
        NotificationManager manager = notificationManager();
        if (manager == null) return;
        ensureChannel();
        manager.notify(NOTIFICATION_ID, buildProgressNotification(displayName, percent));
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
                text = getString(R.string.model_download_done, snapshot.displayName);
                icon = android.R.drawable.stat_sys_download_done;
                break;
            case CANCELLED:
                text = getString(R.string.model_download_cancelled, snapshot.displayName);
                icon = android.R.drawable.stat_notify_error;
                break;
            case ERROR:
            default:
                text = getString(snapshot.failure == Failure.CHECKSUM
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
                .setContentIntent(contentPendingIntent())
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) file.delete();
    }
}
