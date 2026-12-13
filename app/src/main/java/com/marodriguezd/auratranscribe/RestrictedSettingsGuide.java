package com.marodriguezd.auratranscribe;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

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
 * <p>When the guide does not apply (Android &lt; 13, or a store
 * install) {@link #showIfNeeded} returns false and the caller runs
 * its existing direct flow unchanged. A user who already allowed
 * restricted settings just taps "Already done — continue".
 */
public final class RestrictedSettingsGuide {

    private static final String TAG = "RestrictedGuide";

    /** The permission the user is ultimately trying to grant. */
    public enum Target { OVERLAY, ACCESSIBILITY }

    private RestrictedSettingsGuide() { }

    /**
     * True when this install can hit the restricted-settings wall:
     * Android 13+ and not installed by a store. An unknown install
     * source counts as sideloaded — showing the guide to a store user
     * would be harmless, hiding it from a sideloaded user is the bug.
     */
    public static boolean appliesTo(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false;
        try {
            InstallSourceInfo info = context.getPackageManager()
                    .getInstallSourceInfo(context.getPackageName());
            String installer = info.getInstallingPackageName();
            if (installer == null) return true;
            return !"com.android.vending".equals(installer)
                    && !"com.sec.android.app.samsungapps".equals(installer);
        } catch (Exception e) {
            Log.w(TAG, "Install source unknown; assuming sideloaded", e);
            return true;
        }
    }

    /**
     * Shows the guide when it applies and returns true; the caller
     * must then NOT run its usual flow. {@code onContinue} runs the
     * caller's usual "open the target settings screen" action (the
     * user says they already allowed restricted settings, or has just
     * come back from doing it). {@code onDismiss}, when non-null, runs
     * only if the user leaves the guide without choosing either
     * action button, so callers can roll back optimistic state.
     */
    public static boolean showIfNeeded(Activity activity, Target target,
                                       Runnable onContinue, Runnable onDismiss) {
        if (!appliesTo(activity)) return false;
        // The guide is its own screen now (piece 4.3): an intro plus the
        // three steps as numbered rows in a dedicated layout, instead of
        // one concatenated paragraph in a stock message dialog. The
        // actions and the dismiss contract are unchanged.
        View content = LayoutInflater.from(activity)
                .inflate(R.layout.dialog_restricted_settings_guide, null);
        TextView intro = content.findViewById(R.id.txt_guide_intro);
        if (intro != null) intro.setText(R.string.restricted_guide_intro);
        TextView step1 = content.findViewById(R.id.txt_guide_step1);
        if (step1 != null) step1.setText(R.string.restricted_guide_step1);
        TextView step2 = content.findViewById(R.id.txt_guide_step2);
        if (step2 != null) step2.setText(R.string.restricted_guide_step2);
        TextView step3 = content.findViewById(R.id.txt_guide_step3);
        if (step3 != null) {
            step3.setText(target == Target.OVERLAY
                    ? R.string.restricted_guide_step3_overlay
                    : R.string.restricted_guide_step3_accessibility);
        }
        boolean[] acted = {false};
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.restricted_guide_title)
                .setView(content)
                .setPositiveButton(R.string.restricted_guide_open_app_info, (d, w) -> {
                    acted[0] = true;
                    openAppInfo(activity);
                })
                .setNegativeButton(R.string.restricted_guide_continue, (d, w) -> {
                    acted[0] = true;
                    if (onContinue != null) onContinue.run();
                })
                .setNeutralButton(R.string.restricted_guide_later, (d, w) -> { })
                .create();
        dialog.setOnDismissListener(d -> {
            if (!acted[0] && onDismiss != null) onDismiss.run();
        });
        dialog.show();
        return true;
    }

    /** Deep-links to this app's info page, where the overflow menu lives. */
    private static void openAppInfo(Activity activity) {
        try {
            activity.startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.getPackageName())));
        } catch (Throwable t) {
            Log.e(TAG, "Error opening app info", t);
            try {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable t2) {
                Log.e(TAG, "Error opening settings", t2);
            }
        }
    }
}
