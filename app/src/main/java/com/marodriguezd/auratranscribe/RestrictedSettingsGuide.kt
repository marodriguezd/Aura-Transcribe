package com.marodriguezd.auratranscribe

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Step-by-step guide for Android's restricted-settings wall. Since
 * Android 13, an app installed from outside an app store cannot be
 * granted sensitive permissions — "Display over other apps" and
 * accessibility services among them — until the user opens the app's
 * info page, taps the overflow menu and chooses "Allow restricted
 * settings". The platform offers no intent to that screen and no API
 * to skip it, and Aura is distributed outside Google Play, so every
 * user meets the wall with no explanation. This guide is what the app
 * can do instead: when the install is sideloaded, explain the three
 * steps up front and deep-link to the two screens involved.
 *
 * When the guide does not apply (Android < 13, or a store
 * install) [showIfNeeded] returns false and the caller runs
 * its existing direct flow unchanged. A user who already allowed
 * restricted settings just taps "Already done — continue".
 */
object RestrictedSettingsGuide {

    private const val TAG = "RestrictedGuide"

    /** The permission the user is ultimately trying to grant. */
    enum class Target { OVERLAY, ACCESSIBILITY }

    /**
     * True when this install can hit the restricted-settings wall:
     * Android 13+ and not installed by a store. An unknown install
     * source counts as sideloaded — showing the guide to a store user
     * would be harmless, hiding it from a sideloaded user is the bug.
     */
    @JvmStatic
    fun appliesTo(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        try {
            val info = context.packageManager
                .getInstallSourceInfo(context.packageName)
            val installer = info.installingPackageName
            if (installer == null) return true
            return "com.android.vending" != installer
                && "com.sec.android.app.samsungapps" != installer
        } catch (e: Exception) {
            Log.w(TAG, "Install source unknown; assuming sideloaded", e)
            return true
        }
    }

    /**
     * Shows the guide when it applies and returns true; the caller
     * must then NOT run its usual flow. `onContinue` runs the
     * caller's usual "open the target settings screen" action (the
     * user says they already allowed restricted settings, or has just
     * come back from doing it). `onDismiss`, when non-null, runs
     * only if the user leaves the guide without choosing either
     * action button, so callers can roll back optimistic state.
     */
    @JvmStatic
    fun showIfNeeded(
        activity: Activity, target: Target,
        onContinue: Runnable?, onDismiss: Runnable?
    ): Boolean {
        if (!appliesTo(activity)) return false
        // The guide is its own screen now (piece 4.3): an intro plus the
        // three steps as numbered rows in a dedicated layout, instead of
        // one concatenated paragraph in a stock message dialog. The
        // actions and the dismiss contract are unchanged.
        val content = LayoutInflater.from(activity)
            .inflate(R.layout.dialog_restricted_settings_guide, null)
        // The step badges wear the Lamé squircle itself
        // (LENGUAJE.md §3.18): the badge token in primaryContainer.
        // One drawable instance per badge (§3.18, the wave-8
        // prepared fix): a Drawable carries one bounds and one
        // callback, so a shared instance leaves the three seats
        // repainting whichever of them was laid out last.
        content.findViewById<TextView>(R.id.txt_guide_badge1)?.background =
            AuraSquircleDrawable.guideStepBadge(activity)
        content.findViewById<TextView>(R.id.txt_guide_badge2)?.background =
            AuraSquircleDrawable.guideStepBadge(activity)
        content.findViewById<TextView>(R.id.txt_guide_badge3)?.background =
            AuraSquircleDrawable.guideStepBadge(activity)
        val intro = content.findViewById<TextView>(R.id.txt_guide_intro)
        if (intro != null) intro.setText(R.string.restricted_guide_intro)
        val step1 = content.findViewById<TextView>(R.id.txt_guide_step1)
        if (step1 != null) step1.setText(R.string.restricted_guide_step1)
        val step2 = content.findViewById<TextView>(R.id.txt_guide_step2)
        if (step2 != null) step2.setText(R.string.restricted_guide_step2)
        val step3 = content.findViewById<TextView>(R.id.txt_guide_step3)
        if (step3 != null) {
            step3.setText(
                if (target == Target.OVERLAY)
                    R.string.restricted_guide_step3_overlay
                else
                    R.string.restricted_guide_step3_accessibility
            )
        }
        val acted = booleanArrayOf(false)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.restricted_guide_title)
            .setView(content)
            .setPositiveButton(R.string.restricted_guide_open_app_info) { _, _ ->
                acted[0] = true
                openAppInfo(activity)
            }
            .setNegativeButton(R.string.restricted_guide_continue) { _, _ ->
                acted[0] = true
                if (onContinue != null) onContinue.run()
            }
            .setNeutralButton(R.string.restricted_guide_later) { _, _ -> }
            .create()
        dialog.setOnDismissListener {
            if (!acted[0] && onDismiss != null) onDismiss.run()
        }
        dialog.show()
        // The panel itself wears the Lamé curve (§3.18, Neon
        // re-audit nº 3, N-03): the theme overlay's panel is a
        // MaterialShapeDrawable at the circular 26 dp dialog
        // span, so the window background is replaced with the
        // drawable at AuraSquircleLarge (38 dp, n = 3.8) in the
        // MonolithFloating tier, hairline included.
        dialog.window?.setBackgroundDrawable(
            AuraSquircleDrawable.dialogPanel(activity)
        )
        return true
    }

    /** Deep-links to this app's info page, where the overflow menu lives. */
    private fun openAppInfo(activity: Activity) {
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.packageName)
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Error opening app info", t)
            try {
                activity.startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (t2: Throwable) {
                Log.e(TAG, "Error opening settings", t2)
            }
        }
    }
}
