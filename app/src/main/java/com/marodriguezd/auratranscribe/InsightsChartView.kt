package com.marodriguezd.auratranscribe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.google.android.material.color.MaterialColors

/**
 * The Insights activity chart: one bar per day for the last
 * [InsightsStats.ACTIVITY_DAYS] days, oldest first, height
 * proportional to the words dictated that day. Plain [Canvas]
 * drawing in theme colours only (`colorPrimary` bars on a
 * `colorSurfaceContainerHighest` baseline, §3.13); a day with no
 * dictation gets a
 * short stub so the time axis stays readable. The view carries no text —
 * the screen sets a localized content description for accessibility.
 */
class InsightsChartView : View {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stubPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var chartValues = IntArray(0)

    constructor(context: Context) : super(context) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) :
        super(context, attrs, defStyleAttr) {
        init()
    }

    private fun init() {
        barPaint.style = Paint.Style.FILL
        barPaint.color = MaterialColors.getColor(
            this,
            androidx.appcompat.R.attr.colorPrimary, Color.BLACK
        )
        stubPaint.style = Paint.Style.FILL
        stubPaint.color = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurfaceContainerHighest, Color.GRAY
        )
    }

    /** Words per day, oldest first. Copied; `null` clears the chart. */
    fun setValues(wordsPerDay: IntArray?) {
        chartValues = if (wordsPerDay != null) wordsPerDay.clone() else IntArray(0)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = chartValues.size
        if (count == 0) return
        val width = width - paddingLeft - paddingRight
        val height = height - paddingTop - paddingBottom
        if (width <= 0 || height <= 0) return

        var max = 0
        for (value in chartValues) max = maxOf(max, value)

        val slot = width.toFloat() / count
        val barWidth = maxOf(2f, slot * 0.62f)
        val inset = (slot - barWidth) / 2f
        val bottom = (paddingTop + height).toFloat()
        val stubHeight = maxOf(2f, height * 0.03f)
        val radius = barWidth / 2f

        // Baseline the bars sit on.
        rect.set(
            paddingLeft.toFloat(), bottom - stubHeight / 2f,
            (paddingLeft + width).toFloat(), bottom + stubHeight / 2f
        )
        canvas.drawRoundRect(rect, stubHeight / 2f, stubHeight / 2f, stubPaint)

        for (i in 0 until count) {
            val left = paddingLeft + i * slot + inset
            val barHeight = if (max > 0 && chartValues[i] > 0)
                maxOf(stubHeight * 2f, height * (chartValues[i] / max.toFloat()))
            else
                stubHeight
            rect.set(left, bottom - barHeight, left + barWidth, bottom)
            canvas.drawRoundRect(
                rect, radius, radius,
                if (chartValues[i] > 0) barPaint else stubPaint
            )
        }
    }
}
