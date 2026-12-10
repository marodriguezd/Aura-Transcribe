package com.marodriguezd.auratranscribe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityManager;

import com.google.android.material.color.MaterialColors;

/**
 * Living multi-bar waveform.
 *
 * <p>The view owns no animator: every frame advances {@link WaveformEnvelope}
 * from the current level, and it only asks for another frame while the bars are
 * still moving. That keeps it allocation-free in {@code onDraw()}, stops drawing
 * as soon as the wave settles, and degrades to a static envelope when the system
 * disables animations or the user runs TalkBack (touch exploration).</p>
 */
public class WaveformView extends View {
    private static final int BAR_COUNT = WaveformEnvelope.BAR_COUNT;
    private static final float MAX_BAR_HEIGHT_FRACTION = 0.92f;
    /** Gap as a fraction of the bar width; slimmer gaps keep the bars thick
     * enough to read as a wave (not dots) in the 56 dp pill. */
    private static final float GAP_RATIO = 0.65f;
    /** How long a level is trusted before the wave falls back to silence. */
    private static final float LEVEL_TIMEOUT_SECONDS = 0.4f;
    private static final float MAX_FRAME_SECONDS = 0.05f;
    /** Idle breathing is slow, so it redraws at ~20 fps instead of every frame. */
    private static final long IDLE_FRAME_DELAY_MS = 50L;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final float[] barLevels = new float[BAR_COUNT];

    private float level = 0f;
    private long lastLevelNanos = 0L;
    private long startedNanos = 0L;
    private long lastFrameNanos = 0L;
    private int barColor = Color.WHITE;

    public WaveformView(Context c) {
        super(c);
        init();
    }

    public WaveformView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    public WaveformView(Context c, AttributeSet a, int s) {
        super(c, a, s);
        init();
    }

    private void init() {
        paint.setStyle(Paint.Style.FILL);
        barColor = MaterialColors.getColor(this,
                androidx.appcompat.R.attr.colorPrimary, Color.WHITE);
        paint.setColor(barColor);
    }

    public void setBarColor(int color) {
        barColor = color;
        paint.setColor(color);
        invalidate();
    }

    public void setLevel(float value) {
        if (value < 0f) value = 0f;
        if (value > 1f) value = 1f;
        level = value;
        lastLevelNanos = System.nanoTime();
        if (startedNanos == 0L) startedNanos = lastLevelNanos;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        lastFrameNanos = 0L;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = System.nanoTime();
        if (startedNanos == 0L) startedNanos = now;

        float dt = lastFrameNanos == 0L ? 0f : (now - lastFrameNanos) / 1_000_000_000f;
        if (dt > MAX_FRAME_SECONDS) dt = MAX_FRAME_SECONDS;
        lastFrameNanos = now;

        boolean animate = animationsAllowed();
        float effectiveLevel = (now - lastLevelNanos) / 1_000_000_000f > LEVEL_TIMEOUT_SECONDS
                ? 0f : level;
        float timeSeconds = (now - startedNanos) / 1_000_000_000f;

        boolean idle = effectiveLevel <= 0f;
        boolean unsettled = false;
        for (int i = 0; i < BAR_COUNT; i++) {
            float target = idle
                    ? WaveformEnvelope.idleTarget(i, BAR_COUNT, timeSeconds)
                    : WaveformEnvelope.target(effectiveLevel, i, BAR_COUNT, timeSeconds);
            if (animate) {
                if (idle) {
                    barLevels[i] = target;
                } else {
                    barLevels[i] = WaveformEnvelope.advance(barLevels[i], target, dt);
                    if (Math.abs(barLevels[i] - target) > 0.002f) unsettled = true;
                }
            } else {
                barLevels[i] = target;
            }
        }

        drawBars(canvas, w, h);

        if (!animate) return;
        if (idle) {
            postInvalidateDelayed(IDLE_FRAME_DELAY_MS);
        } else if (unsettled) {
            postInvalidateOnAnimation();
        }
    }

    private void drawBars(Canvas canvas, int w, int h) {
        float unit = w / (BAR_COUNT + (BAR_COUNT - 1) * GAP_RATIO);
        float barWidth = Math.max(1f, unit);
        float gap = barWidth * GAP_RATIO;
        float radius = barWidth / 2f;
        float rowWidth = BAR_COUNT * barWidth + (BAR_COUNT - 1) * gap;
        float start = (w - rowWidth) / 2f;
        float minHeight = Math.min(barWidth * 1.15f, h);
        float maxHeight = h * MAX_BAR_HEIGHT_FRACTION;
        float centerY = h / 2f;

        paint.setColor(barColor);
        for (int i = 0; i < BAR_COUNT; i++) {
            float amplitude = Math.max(0f, Math.min(1f, barLevels[i]));
            float height = minHeight + (maxHeight - minHeight) * amplitude;
            float left = start + i * (barWidth + gap);
            float top = centerY - height / 2f;
            barRect.set(left, top, left + barWidth, top + height);

            float weight = WaveformEnvelope.weight(i, BAR_COUNT);
            paint.setAlpha(255 - (int) ((1f - weight) * 70f));
            canvas.drawRoundRect(barRect, radius, radius, paint);
        }
        paint.setAlpha(255);
    }

    private boolean animationsAllowed() {
        if (!ValueAnimator.areAnimatorsEnabled()) return false;
        try {
            AccessibilityManager am = (AccessibilityManager)
                    getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
            return am == null || !am.isTouchExplorationEnabled();
        } catch (Throwable t) {
            return true;
        }
    }
}
