package com.marodriguezd.auratranscribe

import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator

class OverlayScopeController(
    private val service: FloatingOverlayService,
) {
    private val hideRunnable = Runnable { apply() }
    private val holdRecheckRunnable = Runnable { apply(true) }
    private var hidden: Boolean = false
    private var fieldFocused: Boolean = false
    private var stateKnown: Boolean = false
    private var seedRetried: Boolean = false
    private var holdUntil: Long = 0L

    fun isFieldFocused(): Boolean {
        return fieldFocused
    }

    fun setFieldFocused(focused: Boolean) {
        fieldFocused = focused
    }

    fun markStateKnown() {
        stateKnown = true
    }

    fun isSeedRetried(): Boolean {
        return seedRetried
    }

    fun markSeedRetried() {
        seedRetried = true
    }

    fun isHidden(): Boolean {
        return hidden
    }

    fun setHidden(hidden: Boolean) {
        this.hidden = hidden
    }

    fun clearHold() {
        holdUntil = 0L
    }

    fun scheduleHide() {
        val handler = service.mMainHandler ?: return
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, OverlayScopePolicy.HIDE_DELAY_MS)
    }

    fun cancelHide() {
        val handler = service.mMainHandler ?: return
        handler.removeCallbacks(hideRunnable)
    }

    fun noteTouch() {
        holdUntil = SystemClock.elapsedRealtime() + TOUCH_HOLD_MS
        cancelHide()
    }

    private fun isHoldActive(): Boolean {
        return SystemClock.elapsedRealtime() < holdUntil
    }

    private fun scheduleHoldRecheck() {
        val handler = service.mMainHandler ?: return
        val delay = maxOf(0L, holdUntil - SystemClock.elapsedRealtime())
        handler.removeCallbacks(holdRecheckRunnable)
        handler.postDelayed(holdRecheckRunnable, delay + 50L)
    }

    fun show(animate: Boolean) {
        val overlay = service.mOverlayView
        if (service.mIsDestroyed || overlay == null) return
        setVisible(overlay, true, animate)
    }

    fun apply() {
        apply(true)
    }

    fun apply(animate: Boolean) {
        val overlay = service.mOverlayView
        if (service.mIsDestroyed || overlay == null) return
        val accessibilityReady = FloatingDictationAccessibilityService.isEnabled()
        // Without accessibility the keyboard is the only field signal,
        // and the height cached from this window's own insets can be a
        // spurious zero (see FloatingOverlayService.handleImeVisibility):
        // corroborate it with the live WindowManager metrics so a lost
        // or zeroed insets event cannot hide the bubble while the
        // keyboard is genuinely up. With accessibility the corroboration
        // is not consulted and the cached height is passed exactly as
        // before — focus events are the truth in that branch.
        val keyboardVisible = OverlayScopePolicy.keyboardVisible(
            service.mLastImeHeight, if (accessibilityReady) 0 else service.currentImeHeight()
        )
        val show = !OverlayScopePolicy.shouldHideForSnooze(service.mSnooze.isSnoozed(), service.isSessionActive())
            && OverlayScopePolicy.shouldShow(
            service.isFieldScopeEnabled(),
            accessibilityReady,
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
            stateKnown,
            service.isSessionActive(),
            service.isTranscriptWaiting(),
            fieldFocused,
            keyboardVisible
        )
        if (!show && isHoldActive()) {
            scheduleHoldRecheck()
            return
        }
        setVisible(overlay, show, animate)
    }

    private fun setVisible(overlay: View, visible: Boolean, animate: Boolean) {
        if (visible == !hidden) return
        overlay.animate().cancel()
        if (visible) show(overlay, animate)
        else hide(overlay, animate)
    }

    private fun show(overlay: View, animate: Boolean) {
        hidden = false
        // A reappearing pill re-derives its surface from the state, so it
        // never comes back wearing the look it was hidden in.
        service.updatePillGlyph()
        overlay.visibility = View.VISIBLE
        // Spike risk R4: the composition stays alive while the window
        // is GONE, so the host's windowVisible flow follows the same
        // show/hide points and the waveform's frame loop pauses.
        service.mHost?.windowVisible?.value = true
        overlay.alpha = if (animate) 0f else 1f
        if (animate) {
            overlay.animate()
                .alpha(1f)
                .setDuration(FADE_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        service.scheduleInactivityTimer()
    }

    private fun hide(overlay: View, animate: Boolean) {
        cancelHide()
        service.cancelInactivityTimer()
        service.cancelAnimators()
        hidden = true
        if (!animate) {
            overlay.visibility = View.GONE
            service.mHost?.windowVisible?.value = false
            overlay.alpha = 1f
            return
        }
        overlay.animate()
            .alpha(0f)
            .setDuration(FADE_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { finishHide() }
            .start()
    }

    private fun finishHide() {
        val overlay = service.mOverlayView
        if (service.mIsDestroyed || overlay == null) return
        if (!hidden) {
            overlay.alpha = 1f
            return
        }
        overlay.visibility = View.GONE
        service.mHost?.windowVisible?.value = false
        overlay.alpha = 1f
    }

    companion object {
        private const val FADE_MS: Long = 160L
        private const val TOUCH_HOLD_MS: Long = 2500L
    }
}
