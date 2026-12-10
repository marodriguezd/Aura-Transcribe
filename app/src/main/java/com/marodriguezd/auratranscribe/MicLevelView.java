package com.marodriguezd.auratranscribe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.color.MaterialColors;

public class MicLevelView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float current = 0f;
    private float target = 0f;
    private int baseColor = Color.WHITE;
    private ValueAnimator animator;

    public MicLevelView(Context c) {
        super(c);
        init();
    }

    public MicLevelView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    public MicLevelView(Context c, AttributeSet a, int s) {
        super(c, a, s);
        init();
    }

    private void init() {
        paint.setStyle(Paint.Style.FILL);

        baseColor = MaterialColors.getColor(this,
                androidx.appcompat.R.attr.colorPrimary, Color.WHITE);
        paint.setColor(baseColor);
    }

    public void setColor(int color) {
        baseColor = color;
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

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float min = Math.min(getWidth(), getHeight()) / 2f;
        float base = min * 0.42f;
        float extra = min * 0.28f * current;
        float r = base + extra;

        int alphaInner = (int) (45 + 90 * current);

        paint.setColor(baseColor);
        paint.setAlpha(alphaInner);
        canvas.drawCircle(cx, cy, r, paint);

        int alphaOuter = (int) (16 + 40 * current);

        paint.setAlpha(alphaOuter);
        canvas.drawCircle(cx, cy, r * 1.25f, paint);
    }
}
