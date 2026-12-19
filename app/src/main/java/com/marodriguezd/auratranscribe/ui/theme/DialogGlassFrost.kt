package com.marodriguezd.auratranscribe.ui.theme

import android.content.Context
import android.os.Build
import android.view.Window
import android.view.WindowManager

/**
 * Applies the [GlassBlurPolicy] DIALOG verdict to a dialog's
 * window — the polish pass's route D. A dialog (a Compose
 * `Dialog` or a classic alert dialog) lives in its own platform
 * window, so the blur-behind the policy names for
 * [GlassWindowKind.DIALOG] is this kit piece's to apply, through
 * the same [GlassWindowBlur] applier the overlay and the IME use:
 * the host hands over the window once the dialog is shown, and
 * this object reads the platform conditions, asks the pure policy
 * for the radius and pushes the window's attributes back — the
 * IME service's dance, verbatim in shape. A verdict of radius 0
 * (pre-31, or the device's cross-window blur off) clears both
 * knobs, so the dialog renders exactly as it did before this
 * route existed.
 *
 * The reading of the device's cross-window-blur switch is the
 * overlay services' shape: API 31+ only, and any failure reads as
 * off.
 */
object DialogGlassFrost {

    fun apply(context: Context, window: Window?) {
        val win = window ?: return
        val radiusPx = GlassBlurPolicy.blurBehindRadiusPx(
            GlassWindowKind.DIALOG,
            Build.VERSION.SDK_INT,
            isCrossWindowBlurAvailable(context),
            context.resources.displayMetrics.density,
        )
        val attrs = win.attributes
        GlassWindowBlur.apply(attrs, radiusPx)
        win.setAttributes(attrs)
    }

    private fun isCrossWindowBlurAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val wm = context.getSystemService(WindowManager::class.java) ?: return false
        return try {
            wm.isCrossWindowBlurEnabled
        } catch (t: Throwable) {
            false
        }
    }
}
