package dev.notune.transcribe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.color.MaterialColors;

/**
 * Five-bar waveform that reacts to the mic level (0..1).
 *
 * <p>Replaces the circular {@link MicLevelView} glow inside the 1.0.5 dictation
 * pill: a circular glow does not read as a pill and it does not fit the 48 dp
 * resting height, while bars do. Same contract as the glow — one reused
 * {@link ValueAnimator} instead of a fresh one per update, because the mic level
 * arrives ~20 times per second and cancel+recreate churns allocations on the UI
 * thread (visible as dropped frames).
 *
 * <p>The bars stay visible at rest (a short row of ticks) so the pill does not
 * look disabled before the first session, and they never carry information on
 * their own: the status text and content descriptions do.
 */
public class WaveformView extends View {

    private static final int BAR_COUNT = 5;
    /** Relative height of each bar at full level; the centre bar is tallest. */
    private static final float[] BAR_WEIGHTS = {0.55f, 0.8f, 1f, 0.8f, 0.55f};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private float current = 0f;   // 0..1
    private float target = 0f;    // 0..1
    private int barColor = Color.WHITE;
    private ValueAnimator animator;

    public WaveformView(Context c) { super(c); init(); }
    public WaveformView(Context c, AttributeSet a) { super(c, a); init(); }
    public WaveformView(Context c, AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        paint.setStyle(Paint.Style.FILL);
        // Resolve the theme's primary colour from the (Material-themed) context;
        // the pill overrides it with colorOnPrimary in applyOverlayIconTints(),
        // because the pill itself is a primary surface.
        barColor = MaterialColors.getColor(this,
                androidx.appcompat.R.attr.colorPrimary, Color.WHITE);
        paint.setColor(barColor);
    }

    /** Override the bar colour (defaults to the theme's colorPrimary). */
    public void setBarColor(int color) {
        barColor = color;
        paint.setColor(color);
        invalidate();
    }

    /** level: 0..1 */
    public void setLevel(float level) {
        if (level < 0f) level = 0f;
        if (level > 1f) level = 1f;
        if (level == target && Math.abs(current - target) < 0.0001f) {
            return; // no effective change — skip the animation churn
        }
        target = level;

        // One reused animator instead of a fresh ValueAnimator per call (the
        // same allocation rule as MicLevelView).
        if (animator == null) {
            animator = new ValueAnimator();
            animator.setDuration(60); // fast, makes it feel "live"
            animator.addUpdateListener(a -> {
                current = (float) a.getAnimatedValue();
                invalidate();
            });
        } else {
            animator.cancel();
        }
        animator.setFloatValues(current, target);
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null && animator.isRunning()) {
            animator.cancel();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Five bars with equal gaps: 10 % of the width each, 10 % between them,
        // which leaves 5 % of the width as padding on both sides.
        float barWidth = w * 0.10f;
        float gap = w * 0.10f;
        float radius = barWidth / 2f;
        float minHeight = barWidth * 1.2f;
        float maxHeight = h * 0.92f;

        paint.setColor(barColor);
        for (int i = 0; i < BAR_COUNT; i++) {
            float height = minHeight + (maxHeight - minHeight) * current * BAR_WEIGHTS[i];
            float left = i * (barWidth + gap);
            float top = (h - height) / 2f;
            barRect.set(left, top, left + barWidth, top + height);
            canvas.drawRoundRect(barRect, radius, radius, paint);
        }
    }
}
