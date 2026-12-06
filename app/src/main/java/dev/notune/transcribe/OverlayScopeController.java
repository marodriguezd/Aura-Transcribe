package dev.notune.transcribe;

import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

final class OverlayScopeController {
    interface Host {
        View overlayView();

        Handler handler();

        boolean destroyed();

        boolean sessionActive();

        boolean snoozed();

        boolean fieldScopeEnabled();

        boolean accessibilityEnabled();

        int imeHeight();

        void scheduleInactivityTimer();

        void cancelInactivityTimer();

        void cancelAnimators();
    }

    private static final long FADE_MS = 160L;
    private static final long TOUCH_HOLD_MS = 2500L;

    private final Host host;
    private final Runnable hideRunnable = this::apply;
    private final Runnable holdRecheckRunnable = () -> apply(true);
    private boolean hidden;
    private boolean fieldFocused;
    private boolean stateKnown;
    private boolean seedRetried;
    private long holdUntil;

    OverlayScopeController(Host host) {
        this.host = host;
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

    void scheduleHide() {
        Handler handler = host.handler();
        if (handler == null) return;
        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, OverlayScopePolicy.HIDE_DELAY_MS);
    }

    void cancelHide() {
        Handler handler = host.handler();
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
        Handler handler = host.handler();
        if (handler == null) return;
        long delay = Math.max(0L, holdUntil - SystemClock.elapsedRealtime());
        handler.removeCallbacks(holdRecheckRunnable);
        handler.postDelayed(holdRecheckRunnable, delay + 50L);
    }

    void show(boolean animate) {
        View overlay = host.overlayView();
        if (host.destroyed() || overlay == null) return;
        setVisible(overlay, true, animate);
    }

    void apply() {
        apply(true);
    }

    void apply(boolean animate) {
        View overlay = host.overlayView();
        if (host.destroyed() || overlay == null) return;
        boolean show = !OverlayScopePolicy.shouldHideForSnooze(host.snoozed(), host.sessionActive())
                && OverlayScopePolicy.shouldShow(
                host.fieldScopeEnabled(),
                host.accessibilityEnabled(),
                stateKnown,
                host.sessionActive(),
                fieldFocused || host.imeHeight() > 0);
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
        overlay.setVisibility(View.VISIBLE);
        overlay.setAlpha(animate ? 0f : 1f);
        if (animate) {
            overlay.animate()
                    .alpha(1f)
                    .setDuration(FADE_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        host.scheduleInactivityTimer();
    }

    private void hide(View overlay, boolean animate) {
        cancelHide();
        host.cancelInactivityTimer();
        host.cancelAnimators();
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
        View overlay = host.overlayView();
        if (host.destroyed() || overlay == null) return;
        if (!hidden) {
            overlay.setAlpha(1f);
            return;
        }
        overlay.setVisibility(View.GONE);
        overlay.setAlpha(1f);
    }
}
