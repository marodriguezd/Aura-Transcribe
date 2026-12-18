package com.marodriguezd.auratranscribe.ui.theme

import android.view.WindowManager

/**
 * Applies a [GlassBlurPolicy] verdict to a window the app owns —
 * in practice an overlay's `WindowManager.LayoutParams`, at the
 * moment the host adds or updates the view. This is the only
 * Android-bound piece of the glass kit's blur story: the decision
 * is the policy's (pure, JVM-tested), this class only moves the
 * two platform knobs the decision names.
 *
 * Callers must pass a radius obtained from
 * [GlassBlurPolicy.blurBehindRadiusPx] for the same conditions
 * they read from the platform (`Build.VERSION.SDK_INT` and
 * `WindowManager.isCrossWindowBlurEnabled()`): a positive radius
 * only ever comes out of the policy when the API 31+ route exists
 * and the device has cross-window blur on, which is also the only
 * case where [WindowManager.LayoutParams.setBlurBehindRadius]
 * (API 31) may be called. A radius of 0 clears both knobs, so
 * re-applying on a conditions change is idempotent. On pre-31
 * devices the flag bit alone is cleared — it can never have been
 * set through this policy there, and the radius accessors do not
 * exist yet.
 */
object GlassWindowBlur {

    fun apply(params: WindowManager.LayoutParams, blurBehindRadiusPx: Int) {
        if (blurBehindRadiusPx > 0) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.setBlurBehindRadius(blurBehindRadiusPx)
        } else {
            clear(params)
        }
    }

    fun clear(params: WindowManager.LayoutParams) {
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        if (android.os.Build.VERSION.SDK_INT >= GlassBlurPolicy.CROSS_WINDOW_BLUR_MIN_SDK) {
            params.setBlurBehindRadius(0)
        }
    }
}
