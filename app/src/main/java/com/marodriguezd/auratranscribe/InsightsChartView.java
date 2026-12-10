package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.color.MaterialColors;

/**
 * The Insights activity chart: one bar per day for the last
 * {@link InsightsStats#ACTIVITY_DAYS} days, oldest first, height
 * proportional to the words dictated that day. Plain {@link Canvas}
 * drawing in theme colours only ({@code colorPrimary} bars on a
 * {@code colorSurfaceVariant} baseline); a day with no dictation gets a
 * short stub so the time axis stays readable. The view carries no text —
 * the screen sets a localized content description for accessibility.
 */
public class InsightsChartView extends View {

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int[] values = new int[0];

    public InsightsChartView(Context context) {
        super(context);
        init();
    }

    public InsightsChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public InsightsChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(MaterialColors.getColor(this,
                androidx.appcompat.R.attr.colorPrimary, Color.BLACK));
        stubPaint.setStyle(Paint.Style.FILL);
        stubPaint.setColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorSurfaceVariant, Color.GRAY));
    }

    /** Words per day, oldest first. Copied; {@code null} clears the chart. */
    public void setValues(int[] wordsPerDay) {
        values = wordsPerDay != null ? wordsPerDay.clone() : new int[0];
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int count = values.length;
        if (count == 0) return;
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return;

        int max = 0;
        for (int value : values) max = Math.max(max, value);

        float slot = (float) width / count;
        float barWidth = Math.max(2f, slot * 0.62f);
        float inset = (slot - barWidth) / 2f;
        float bottom = getPaddingTop() + height;
        float stubHeight = Math.max(2f, height * 0.03f);
        float radius = barWidth / 2f;

        // Baseline the bars sit on.
        rect.set(getPaddingLeft(), bottom - stubHeight / 2f,
                getPaddingLeft() + width, bottom + stubHeight / 2f);
        canvas.drawRoundRect(rect, stubHeight / 2f, stubHeight / 2f, stubPaint);

        for (int i = 0; i < count; i++) {
            float left = getPaddingLeft() + i * slot + inset;
            float barHeight = max > 0 && values[i] > 0
                    ? Math.max(stubHeight * 2f, height * (values[i] / (float) max))
                    : stubHeight;
            rect.set(left, bottom - barHeight, left + barWidth, bottom);
            canvas.drawRoundRect(rect, radius, radius,
                    values[i] > 0 ? barPaint : stubPaint);
        }
    }
}
