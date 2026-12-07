package dev.notune.transcribe;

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

    interface Host {
        WindowManager windowManager();

        int bubbleX();

        int bubbleY();

        int screenWidth();

        int screenHeight();

        int navBarInset();

        boolean isTouchExplorationEnabled();

        void tickBubble(int feedbackConstant);
    }

    private final Context context;
    private final Host host;
    private View view;
    private View circle;
    private WindowManager.LayoutParams params;
    private boolean attached;
    private boolean hovering;

    OverlayDismissTarget(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    View view() {
        return view;
    }

    boolean isHovering() {
        return hovering;
    }

    void show() {
        WindowManager wm = host.windowManager();
        if (wm == null) return;
        if (view == null) setup();
        if (view != null && !attached) {
            try {
                view.setAlpha(0f);
                view.setScaleX(0.6f);
                view.setScaleY(0.6f);
                wm.addView(view, params);
                attached = true;
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
            } catch (Throwable t) {
                Log.w(TAG, "Failed to show dismiss target overlay", t);
            }
        }
        setHover(false);
    }

    void updateHover(float rawX, float rawY) {
        if (!attached || view == null || params == null) return;
        float density = context.getResources().getDisplayMetrics().density;
        boolean over = isOverTarget(rawX, rawY, host.bubbleX(), host.bubbleY(),
                host.screenWidth(), host.screenHeight(), params.y, density);
        if (over != hovering) {
            setHover(over);
            if (over) host.tickBubble(HapticFeedbackConstants.LONG_PRESS);
        }
    }

    void hide() {
        WindowManager wm = host.windowManager();
        if (wm != null && view != null && attached) {
            view.animate()
                    .alpha(0f)
                    .scaleX(0.6f)
                    .scaleY(0.6f)
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (attached && host.windowManager() != null && view != null) {
                            try {
                                host.windowManager().removeView(view);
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
        WindowManager wm = host.windowManager();
        if (!attached || wm == null || view == null) return;
        try {
            if (view.isAttachedToWindow()) wm.removeView(view);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to remove dismiss target view on destroy", t);
        }
        attached = false;
    }

    private void setup() {
        Context night = ThemePrefs.wrapForNight(context, ThemePrefs.getMode(context));
        Context themed = new ContextThemeWrapper(night, R.style.AppTheme);
        view = LayoutInflater.from(themed).inflate(R.layout.overlay_dismiss_target, null);
        circle = view.findViewById(R.id.dismiss_target_circle);
        float density = context.getResources().getDisplayMetrics().density;
        params = new WindowManager.LayoutParams(
                (int) (72 * density),
                (int) (72 * density),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = host.navBarInset() + (int) (36 * density);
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
        if (host.isTouchExplorationEnabled()) {
            circle.setScaleX(1f);
            circle.setScaleY(1f);
        } else if (over) {
            circle.animate().scaleX(1.25f).scaleY(1.25f).setDuration(120).start();
        } else {
            circle.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120).start();
        }
    }
}
