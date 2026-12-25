package com.marodriguezd.auratranscribe.ui.theme

import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi

/**
 * Applies a [GlassBlurPolicy] verdict to a window the app owns —
 * in practice an overlay's `WindowManager.LayoutParams`, at the
 * moment the host adds or updates the view, the IME window's
 * attributes, which the `InputMethodService` pushes back through
 * `Window.setAttributes` (V6R), or a dialog window's attributes,
 * which [DialogGlassFrost] pushes the same way (route D). This
 * is the only
 * Android-bound piece of the glass kit's blur story: the decision
 * is the policy's (pure, JVM-tested), this class only moves the
 * two platform knobs the decision names.
 *
 * Callers must pass a radius obtained from
 * [GlassBlurPolicy.blurBehindRadiusPx] for the same conditions
 * they read from the platform (`Build.VERSION.SDK_INT` and
 * [isCrossWindowBlurAvailable]): a positive radius
 * only ever comes out of the policy when the API 31+ route exists
 * and the device has cross-window blur on, which is also the only
 * case where [WindowManager.LayoutParams.setBlurBehindRadius]
 * (API 31) may be called. A radius of 0 clears both knobs, so
 * re-applying on a conditions change is idempotent. On pre-31
 * devices the flag bit alone is cleared — it can never have been
 * set through this policy there, and the radius accessors do not
 * exist yet. The radius setter itself is isolated in a
 * `@RequiresApi` helper below, so lint can verify the contract
 * the policy's runtime check alone cannot show it.
 */
object GlassWindowBlur {

    /**
     * The one reading of the device's cross-window-blur switch
     * every glass window host shares (dialogs, the IME, both
     * overlay services): API 31+ only, the window service looked
     * up fresh and null-checked, and any platform failure reads
     * as off.
     */
    fun isCrossWindowBlurAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val wm = context.getSystemService(WindowManager::class.java) ?: return false
        return try {
            wm.isCrossWindowBlurEnabled
        } catch (t: Throwable) {
            false
        }
    }

    fun apply(params: WindowManager.LayoutParams, blurBehindRadiusPx: Int) {
        if (blurBehindRadiusPx > 0) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            if (Build.VERSION.SDK_INT >= GlassBlurPolicy.CROSS_WINDOW_BLUR_MIN_SDK) {
                setBlurBehindRadius(params, blurBehindRadiusPx)
            }
        } else {
            clear(params)
        }
    }

    fun clear(params: WindowManager.LayoutParams) {
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        if (Build.VERSION.SDK_INT >= GlassBlurPolicy.CROSS_WINDOW_BLUR_MIN_SDK) {
            setBlurBehindRadius(params, 0)
        }
    }

    /**
     * [WindowManager.LayoutParams.setBlurBehindRadius] is API 31;
     * both callers reach this helper only behind the SDK check
     * against [GlassBlurPolicy.CROSS_WINDOW_BLUR_MIN_SDK] — the
     * same shape `AudioDeviceManager` uses for its API 31 routing
     * path. (`FLAG_BLUR_BEHIND` needs no such guard: it is a
     * compile-time constant, inlined at every access.)
     */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun setBlurBehindRadius(params: WindowManager.LayoutParams, radiusPx: Int) {
        params.setBlurBehindRadius(radiusPx)
    }
}
