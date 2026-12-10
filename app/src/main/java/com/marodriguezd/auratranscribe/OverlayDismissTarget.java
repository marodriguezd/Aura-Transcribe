package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;

final class OverlayDismissTarget {
    private static final String TAG = "OverlayDismissTarget";

    private final FloatingOverlayService service;
    private View view;
    private View circle;
    private View icon;
    private WindowManager.LayoutParams params;
    private boolean attached;
    private boolean hovering;

    OverlayDismissTarget(FloatingOverlayService service) {
        this.service = service;
    }

    View view() {
        return view;
    }

    boolean isHovering() {
        return hovering;
    }

    void show() {
        WindowManager wm = service.mWindowManager;
        if (wm == null) return;
        if (view == null) setup();
        if (view != null && !attached) {
            try {
                view.setAlpha(0f);
                view.setScaleX(0.6f);
                view.setScaleY(0.6f);
                wm.addView(view, params);
                attached = true;
                view.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                        .start();
            } catch (Throwable t) {
                Log.w(TAG, "Failed to show dismiss target overlay", t);
            }
        }
        setHover(false);
    }

    void updateHover(float rawX, float rawY) {
        if (!attached || view == null || params == null) return;
        float density = service.getResources().getDisplayMetrics().density;
        boolean over = isOverTarget(rawX, rawY, service.mParams.x, service.mParams.y,
                service.getRealScreenWidth(), service.getRealScreenHeight(), params.y, density);
        if (over != hovering) {
            setHover(over);
            if (over) service.tickBubble(HapticFeedbackConstants.LONG_PRESS);
        }
    }

    void hide() {
        WindowManager wm = service.mWindowManager;
        if (wm != null && view != null && attached) {
            view.animate()
                    .alpha(0f)
                    .scaleX(0.6f)
                    .scaleY(0.6f)
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (attached && service.mWindowManager != null && view != null) {
                            try {
                                service.mWindowManager.removeView(view);
                            } catch (Throwable t) {
                                Log.w(TAG, "Failed to remove dismiss target view", t);
                            }
                            attached = false;
                        }
                    })
                    .start();
        }
        hovering = false;
    }

    void destroy() {
        WindowManager wm = service.mWindowManager;
        if (!attached || wm == null || view == null) return;
        try {
            if (view.isAttachedToWindow()) wm.removeView(view);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to remove dismiss target view on destroy", t);
        }
        attached = false;
    }

    private void setup() {
        Context night = ThemePrefs.wrapForNight(service, ThemePrefs.getMode(service));
        Context themed = new ContextThemeWrapper(night, R.style.AppTheme);
        view = LayoutInflater.from(themed).inflate(R.layout.overlay_dismiss_target, null);
        circle = view.findViewById(R.id.dismiss_target_circle);
        icon = view.findViewById(R.id.dismiss_target_icon);
        float density = service.getResources().getDisplayMetrics().density;
        params = new WindowManager.LayoutParams(
                (int) (72 * density),
                (int) (72 * density),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = service.systemBarInsets()[1] + (int) (36 * density);
    }

    /** Whether the drag is close enough to the hide target to arm it. */
    static boolean isOverTarget(float rawX, float rawY, int bubbleX, int bubbleY,
                                int screenWidth, int screenHeight, int targetY, float density) {
        float targetCenterX = screenWidth / 2f;
        float targetCenterY = screenHeight - targetY - (36 * density);
        float bubbleCenterX = bubbleX + (32 * density);
        float bubbleCenterY = bubbleY + (32 * density);
        double bubbleDist = Math.hypot(bubbleCenterX - targetCenterX, bubbleCenterY - targetCenterY);
        double touchDist = Math.hypot(rawX - targetCenterX, rawY - targetCenterY);
        float threshold = 100 * density;
        return bubbleDist < threshold || touchDist < threshold;
    }

    private void setHover(boolean over) {
        hovering = over;
        if (circle == null) return;
        circle.setBackgroundResource(
                over ? R.drawable.bg_dismiss_circle_hover : R.drawable.bg_dismiss_circle);
        if (service.isTouchExplorationEnabled()) {
            circle.setScaleX(1f);
            circle.setScaleY(1f);
            if (icon != null) {
                icon.setScaleX(1f);
                icon.setScaleY(1f);
                icon.setAlpha(1f);
            }
            return;
        }
        circle.animate()
                .scaleX(over ? 1.22f : 1.0f)
                .scaleY(over ? 1.22f : 1.0f)
                .setDuration(140)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
        if (icon != null) {
            icon.animate()
                    .scaleX(over ? 1.15f : 1.0f)
                    .scaleY(over ? 1.15f : 1.0f)
                    .alpha(over ? 1.0f : 0.85f)
                    .setDuration(140)
                    .start();
        }
    }
}
