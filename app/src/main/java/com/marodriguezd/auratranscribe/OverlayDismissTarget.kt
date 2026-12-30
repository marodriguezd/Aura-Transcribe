package com.marodriguezd.auratranscribe

import android.graphics.PixelFormat
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.marodriguezd.auratranscribe.ui.bubble.BubbleComposeHost
import com.marodriguezd.auratranscribe.ui.bubble.BubbleDismissTargetContent
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import kotlin.math.hypot
import kotlinx.coroutines.flow.MutableStateFlow

class OverlayDismissTarget(
    private val service: FloatingOverlayService,
) {
    private var host: BubbleComposeHost? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached: Boolean = false
    private var hovering: Boolean = false
    private val hoverState = MutableStateFlow(false)

    fun view(): View? {
        return host?.view
    }

    fun isHovering(): Boolean {
        return hovering
    }

    fun show() {
        val wm = service.mWindowManager ?: return
        if (host == null) setup()
        val view = host?.view
        if (view != null && !attached) {
            try {
                view.alpha = 0f
                view.scaleX = 0.6f
                view.scaleY = 0.6f
                wm.addView(view, params)
                attached = true
                view.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.2f))
                    .start()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to show dismiss target overlay", t)
            }
        }
        setHover(false)
    }

    fun updateHover(rawX: Float, rawY: Float) {
        val view = host?.view
        val params = this.params
        if (!attached || view == null || params == null) return
        val density = service.resources.displayMetrics.density
        val bubbleParams = service.mParams ?: return
        val over = isOverTarget(
            rawX, rawY, bubbleParams.x, bubbleParams.y,
            service.getRealScreenWidth(), service.getRealScreenHeight(), params.y, density
        )
        if (over != hovering) {
            setHover(over)
            if (over) service.tickBubble(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun hide() {
        val wm = service.mWindowManager
        val view = host?.view
        if (wm != null && view != null && attached) {
            view.animate()
                .alpha(0f)
                .scaleX(0.6f)
                .scaleY(0.6f)
                .setDuration(150)
                .withEndAction {
                    if (attached && service.mWindowManager != null && host?.view != null) {
                        try {
                            service.mWindowManager?.removeView(host?.view)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed to remove dismiss target view", t)
                        }
                        attached = false
                    }
                }
                .start()
        }
        hovering = false
    }

    fun destroy() {
        val wm = service.mWindowManager
        val view = host?.view
        if (attached && wm != null && view != null) {
            try {
                if (view.isAttachedToWindow) wm.removeView(view)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to remove dismiss target view on destroy", t)
            }
            attached = false
        }
        // The View era kept the inflated view for the next show; the
        // Compose host's lifecycle is spent once destroyed, so the
        // next show builds a fresh host in setup() instead.
        host?.dispose()
        host = null
    }

    private fun setup() {
        val night = ThemePrefs.wrapForNight(service, ThemePrefs.getMode(service))
        val themed = ContextThemeWrapper(night, R.style.AppTheme)
        val host = BubbleComposeHost(themed)
        host.create()
        host.setContent {
            val hover by hoverState.collectAsState()
            AuraTheme(darkTheme = ThemePrefs.isNight(night)) {
                BubbleDismissTargetContent(hover)
            }
        }
        this.host = host
        val density = service.resources.displayMetrics.density
        // The window is 96 dp since wave 4: the target's 72 dp
        // body plus the 12 dp margin its dual shadow needs on
        // every side (the pill window keeps the same kind of
        // margin). The bottom offset falls by the margin, so the
        // body's centre rests exactly where the old 72 dp
        // window's centre rested — the target does not move on
        // screen, and isOverTarget's centre math follows the
        // window's new half (48 dp).
        params = WindowManager.LayoutParams(
            (96 * density).toInt(),
            (96 * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params?.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params?.y = service.systemBarInsets()[1] + (24 * density).toInt()
    }

    private fun setHover(over: Boolean) {
        hovering = over
        hoverState.value = over
    }

    companion object {
        private const val TAG = "OverlayDismissTarget"

        /** Whether the drag is close enough to the hide target to arm it. */
        @JvmStatic
        fun isOverTarget(
            rawX: Float,
            rawY: Float,
            bubbleX: Int,
            bubbleY: Int,
            screenWidth: Int,
            screenHeight: Int,
            targetY: Int,
            density: Float,
        ): Boolean {
            val targetCenterX = screenWidth / 2f
            // Half the 96 dp window (wave 4): the target's centre
            // sits that far above the window's bottom offset.
            val targetCenterY = screenHeight - targetY - (48 * density)
            val bubbleCenterX = bubbleX + (32 * density)
            val bubbleCenterY = bubbleY + (32 * density)
            val bubbleDist = hypot(bubbleCenterX - targetCenterX, bubbleCenterY - targetCenterY)
            val touchDist = hypot(rawX - targetCenterX, rawY - targetCenterY)
            val threshold = 100 * density
            return bubbleDist < threshold || touchDist < threshold
        }
    }
}
