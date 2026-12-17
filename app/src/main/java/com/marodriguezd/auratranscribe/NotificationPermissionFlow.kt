package com.marodriguezd.auratranscribe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat

/**
 * The one "ask for the notification permission, then start the download
 * anyway" flow, shared by every screen that starts a model download
 * (feat/app-layer-dedup). Before this class the flow was copied four
 * times — first-run chooser in `MainActivity`, catalog download
 * and pack install in `ModelsActivity`, companion download in
 * `PostProcessSettingsActivity` — each with its own pending slot
 * and its own copy of the SDK/permission checks.
 *
 * The contract is identical everywhere: below API 33 there is no
 * runtime permission, so the start runs at once; on API 33+ an already
 * granted permission also runs at once; otherwise the start is stashed
 * and the permission is requested. The permission only controls the
 * download's progress notification, so the result callback runs the
 * stashed start *whether or not* the permission was granted —
 * the caller only uses [wasDenied] to tell the user the download
 * will proceed without a notification.
 *
 * One instance per (screen, launcher) pair: the launcher itself
 * stays registered by its owning activity, this class only owns the
 * pending start and the two decisions, which are pure and unit-tested.
 */
class NotificationPermissionFlow {

    private var pendingStart: Runnable? = null

    /**
     * Runs `start` now when no request is needed; otherwise stashes
     * it and launches the permission request. Returns true when a
     * request was launched (the start is pending, see [takePending]).
     */
    fun startOrRequest(
        context: Context, launcher: ActivityResultLauncher<Array<String>>,
        start: Runnable
    ): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!needsRequest(Build.VERSION.SDK_INT, granted)) {
            start.run()
            return false
        }
        stash(start)
        launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        return true
    }

    fun stash(start: Runnable) {
        pendingStart = start
    }

    fun hasPending(): Boolean {
        return pendingStart != null
    }

    /** Takes the stashed start, clearing the slot; null when nothing was pending. */
    fun takePending(): Runnable? {
        val start = pendingStart
        pendingStart = null
        return start
    }

    companion object {

        /** Pure decision: a runtime request is needed only on API 33+ without the grant. */
        @JvmStatic
        fun needsRequest(sdkInt: Int, permissionGranted: Boolean): Boolean {
            return sdkInt >= Build.VERSION_CODES.TIRAMISU && !permissionGranted
        }

        /** Pure decision: the user explicitly denied the permission in the result. */
        @JvmStatic
        fun wasDenied(sdkInt: Int, granted: Boolean?): Boolean {
            return sdkInt >= Build.VERSION_CODES.TIRAMISU && granted == false
        }

        /** Whether the `POST_NOTIFICATIONS` entry of a permission result was a denial. */
        @JvmStatic
        fun wasDenied(result: Map<String, Boolean>?): Boolean {
            return wasDenied(
                Build.VERSION.SDK_INT,
                if (result != null) result[Manifest.permission.POST_NOTIFICATIONS] else null
            )
        }
    }
}
