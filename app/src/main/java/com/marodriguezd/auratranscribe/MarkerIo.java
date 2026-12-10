package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The one shared asynchronous path for marker/config file I/O. Marker
 * reads and writes used to run under three different rules (an executor
 * in {@code SettingsManager}, a raw thread per write in
 * {@code MainActivity}, the UI thread with {@code fsync} in
 * {@code ModelsActivity}); everything that is not already on a dedicated
 * lane of its own (credentials, overlay position) goes through this
 * single-thread executor instead, so writes stay ordered and no screen
 * does disk I/O on the main thread. Callbacks are delivered on the main
 * thread.
 */
final class MarkerIo {
    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "marker-io");
                thread.setDaemon(true);
                return thread;
            });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MarkerIo() {
    }

    /** The shared lane, for compound jobs (snapshots, listings). */
    static ExecutorService executor() {
        return EXECUTOR;
    }

    static void readStringAsync(Context context, String name, String defaultValue,
                                Consumer<String> onMain) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            String value = MarkerFileHelper.readString(app, name, defaultValue);
            if (onMain != null) MAIN.post(() -> onMain.accept(value));
        });
    }

    static void writeStringAsync(Context context, String name, String value) {
        writeStringAsync(context, name, value, null);
    }

    static void writeStringAsync(Context context, String name, String value,
                                 Runnable onMainDone) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            MarkerFileHelper.writeString(app, name, value);
            if (onMainDone != null) MAIN.post(onMainDone);
        });
    }

    static void setExistsAsync(Context context, String name, boolean present) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> MarkerFileHelper.setExists(app, name, present));
    }
}
