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

public class WaveformView extends View {
    private static final int BAR_COUNT = 5;
    private static final float[] BAR_WEIGHTS = {0.55f, 0.8f, 1f, 0.8f, 0.55f};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private float current = 0f;
    private float target = 0f;
    private int barColor = Color.WHITE;
    private ValueAnimator animator;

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

    public void setLevel(float level) {
        if (level < 0f) level = 0f;
        if (level > 1f) level = 1f;
        if (level == target && Math.abs(current - target) < 0.0001f) return;
        target = level;

        if (animator == null) {
            animator = new ValueAnimator();
            animator.setDuration(60);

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
        if (animator != null && animator.isRunning()) animator.cancel();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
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
