package com.marodriguezd.auratranscribe;

import android.os.Build;
import android.os.Handler;
import android.util.Log;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

final class OverlayScopeController {
    private static final long FADE_MS = 160L;
    private static final long TOUCH_HOLD_MS = 2500L;

    private final FloatingOverlayService service;
    private final Runnable hideRunnable = this::apply;
    private final Runnable holdRecheckRunnable = () -> apply(true);
    private boolean hidden;
    private boolean fieldFocused;
    private boolean stateKnown;
    private boolean seedRetried;
    private long holdUntil;

    OverlayScopeController(FloatingOverlayService service) {
        this.service = service;
    }

    boolean isFieldFocused() {
        return fieldFocused;
    }

    void setFieldFocused(boolean focused) {
        fieldFocused = focused;
    }

    void markStateKnown() {
        stateKnown = true;
    }

    boolean isSeedRetried() {
        return seedRetried;
    }

    void markSeedRetried() {
        seedRetried = true;
    }

    boolean isHidden() {
        return hidden;
    }

    void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    void clearHold() {
        holdUntil = 0L;
    }

    // TEMPORARY probe field (see FloatingOverlayService.IME_PROBE_TAG).
    private String mProbeLastApply;

    void scheduleHide() {
        Log.i(FloatingOverlayService.IME_PROBE_TAG, "scheduleHide posted");
        Handler handler = service.mMainHandler;
        if (handler == null) return;
        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, OverlayScopePolicy.HIDE_DELAY_MS);
    }

    void cancelHide() {
        Handler handler = service.mMainHandler;
        if (handler != null) handler.removeCallbacks(hideRunnable);
    }

    void noteTouch() {
        holdUntil = SystemClock.elapsedRealtime() + TOUCH_HOLD_MS;
        cancelHide();
    }

    private boolean isHoldActive() {
        return SystemClock.elapsedRealtime() < holdUntil;
    }

    private void scheduleHoldRecheck() {
        Handler handler = service.mMainHandler;
        if (handler == null) return;
        long delay = Math.max(0L, holdUntil - SystemClock.elapsedRealtime());
        handler.removeCallbacks(holdRecheckRunnable);
        handler.postDelayed(holdRecheckRunnable, delay + 50L);
    }

    void show(boolean animate) {
        View overlay = service.mOverlayView;
        if (service.mIsDestroyed || overlay == null) return;
        setVisible(overlay, true, animate);
    }

    void apply() {
        apply(true);
    }

    void apply(boolean animate) {
        View overlay = service.mOverlayView;
        if (service.mIsDestroyed || overlay == null) return;
        boolean accessibilityReady = FloatingDictationAccessibilityService.isEnabled();
        // Without accessibility the keyboard is the only field signal,
        // and the height cached from this window's own insets can be a
        // spurious zero (see FloatingOverlayService.handleImeVisibility):
        // corroborate it with the live WindowManager metrics so a lost
        // or zeroed insets event cannot hide the bubble while the
        // keyboard is genuinely up. With accessibility the corroboration
        // is not consulted and the cached height is passed exactly as
        // before — focus events are the truth in that branch.
        boolean keyboardVisible = OverlayScopePolicy.keyboardVisible(
                service.mLastImeHeight, accessibilityReady ? 0 : service.currentImeHeight());
        boolean show = !OverlayScopePolicy.shouldHideForSnooze(service.mSnooze.isSnoozed(), service.isSessionActive())
                && OverlayScopePolicy.shouldShow(
                service.isFieldScopeEnabled(),
                accessibilityReady,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                stateKnown,
                service.isSessionActive(),
                service.isTranscriptWaiting(),
                fieldFocused,
                keyboardVisible);
        String probeState = "show=" + show + " kbVis=" + keyboardVisible
                + " cached=" + service.mLastImeHeight
                + " field=" + fieldFocused + " known=" + stateKnown
                + " a11y=" + accessibilityReady;
        if (!probeState.equals(mProbeLastApply)) {
            mProbeLastApply = probeState;
            Log.i(FloatingOverlayService.IME_PROBE_TAG, "scope apply " + probeState);
        }
        if (!show && isHoldActive()) {
            scheduleHoldRecheck();
            return;
        }
        setVisible(overlay, show, animate);
    }

    private void setVisible(View overlay, boolean visible, boolean animate) {
        if (visible == !hidden) return;
        overlay.animate().cancel();
        if (visible) show(overlay, animate);
        else hide(overlay, animate);
    }

    private void show(View overlay, boolean animate) {
        hidden = false;
        // A reappearing pill re-derives its surface from the state, so it
        // never comes back wearing the look it was hidden in.
        service.updatePillGlyph();
        overlay.setVisibility(View.VISIBLE);
        overlay.setAlpha(animate ? 0f : 1f);
        if (animate) {
            overlay.animate()
                    .alpha(1f)
                    .setDuration(FADE_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        service.scheduleInactivityTimer();
    }

    private void hide(View overlay, boolean animate) {
        cancelHide();
        service.cancelInactivityTimer();
        service.cancelAnimators();
        hidden = true;
        if (!animate) {
            overlay.setVisibility(View.GONE);
            overlay.setAlpha(1f);
            return;
        }
        overlay.animate()
                .alpha(0f)
                .setDuration(FADE_MS)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(this::finishHide)
                .start();
    }

    private void finishHide() {
        View overlay = service.mOverlayView;
        if (service.mIsDestroyed || overlay == null) return;
        if (!hidden) {
            overlay.setAlpha(1f);
            return;
        }
        overlay.setVisibility(View.GONE);
        overlay.setAlpha(1f);
    }
}
