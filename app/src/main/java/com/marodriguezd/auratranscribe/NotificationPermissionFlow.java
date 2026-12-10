package com.marodriguezd.auratranscribe;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.activity.result.ActivityResultLauncher;
import androidx.core.content.ContextCompat;

import java.util.Map;

/**
 * The one "ask for the notification permission, then start the download
 * anyway" flow, shared by every screen that starts a model download
 * (feat/app-layer-dedup). Before this class the flow was copied four
 * times — first-run chooser in {@code MainActivity}, catalog download
 * and pack install in {@code ModelsActivity}, companion download in
 * {@code PostProcessSettingsActivity} — each with its own pending slot
 * and its own copy of the SDK/permission checks.
 *
 * <p>The contract is identical everywhere: below API 33 there is no
 * runtime permission, so the start runs at once; on API 33+ an already
 * granted permission also runs at once; otherwise the start is stashed
 * and the permission is requested. The permission only controls the
 * download's progress notification, so the result callback runs the
 * stashed start <em>whether or not</em> the permission was granted —
 * the caller only uses {@link #wasDenied} to tell the user the download
 * will proceed without a notification.
 *
 * <p>One instance per (screen, launcher) pair: the launcher itself
 * stays registered by its owning activity, this class only owns the
 * pending start and the two decisions, which are pure and unit-tested.
 */
final class NotificationPermissionFlow {

    private Runnable pendingStart;

    /** Pure decision: a runtime request is needed only on API 33+ without the grant. */
    static boolean needsRequest(int sdkInt, boolean permissionGranted) {
        return sdkInt >= Build.VERSION_CODES.TIRAMISU && !permissionGranted;
    }

    /** Pure decision: the user explicitly denied the permission in the result. */
    static boolean wasDenied(int sdkInt, Boolean granted) {
        return sdkInt >= Build.VERSION_CODES.TIRAMISU && Boolean.FALSE.equals(granted);
    }

    /** Whether the {@code POST_NOTIFICATIONS} entry of a permission result was a denial. */
    static boolean wasDenied(Map<String, Boolean> result) {
        return wasDenied(Build.VERSION.SDK_INT,
                result != null ? result.get(Manifest.permission.POST_NOTIFICATIONS) : null);
    }

    /**
     * Runs {@code start} now when no request is needed; otherwise stashes
     * it and launches the permission request. Returns true when a
     * request was launched (the start is pending, see {@link #takePending}).
     */
    boolean startOrRequest(Context context, ActivityResultLauncher<String[]> launcher,
                           Runnable start) {
        boolean granted = ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        if (!needsRequest(Build.VERSION.SDK_INT, granted)) {
            start.run();
            return false;
        }
        stash(start);
        launcher.launch(new String[]{Manifest.permission.POST_NOTIFICATIONS});
        return true;
    }

    void stash(Runnable start) {
        pendingStart = start;
    }

    boolean hasPending() {
        return pendingStart != null;
    }

    /** Takes the stashed start, clearing the slot; null when nothing was pending. */
    Runnable takePending() {
        Runnable start = pendingStart;
        pendingStart = null;
        return start;
    }
}
