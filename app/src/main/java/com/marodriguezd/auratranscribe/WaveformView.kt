package com.marodriguezd.auratranscribe

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityManager
import com.google.android.material.color.MaterialColors

/**
 * Living multi-bar waveform.
 *
 * The view owns no animator: every frame advances [WaveformEnvelope]
 * from the current level, and it only asks for another frame while the bars are
 * still moving. That keeps it allocation-free in `onDraw()`, stops drawing
 * as soon as the wave settles, and degrades to a static envelope when the system
 * disables animations or the user runs TalkBack (touch exploration).
 */
class WaveformView : View {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barRect = RectF()
    private val barLevels = FloatArray(BAR_COUNT)

    private var level = 0f
    private var lastLevelNanos = 0L
    private var startedNanos = 0L
    private var lastFrameNanos = 0L
    private var barColor = Color.WHITE

    constructor(c: Context) : super(c) {
        init()
    }

    constructor(c: Context, a: AttributeSet?) : super(c, a) {
        init()
    }

    constructor(c: Context, a: AttributeSet?, s: Int) : super(c, a, s) {
        init()
    }

    private fun init() {
        paint.style = Paint.Style.FILL
        barColor = MaterialColors.getColor(
            this,
            androidx.appcompat.R.attr.colorPrimary, Color.WHITE
        )
        paint.color = barColor
    }

    fun setBarColor(color: Int) {
        barColor = color
        paint.color = color
        invalidate()
    }

    fun setLevel(valueIn: Float) {
        var value = valueIn
        if (value < 0f) value = 0f
        if (value > 1f) value = 1f
        level = value
        lastLevelNanos = System.nanoTime()
        if (startedNanos == 0L) startedNanos = lastLevelNanos
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        lastFrameNanos = 0L
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val now = System.nanoTime()
        if (startedNanos == 0L) startedNanos = now

        var dt = if (lastFrameNanos == 0L) 0f else (now - lastFrameNanos) / 1_000_000_000f
        if (dt > MAX_FRAME_SECONDS) dt = MAX_FRAME_SECONDS
        lastFrameNanos = now

        val animate = animationsAllowed()
        val effectiveLevel = if ((now - lastLevelNanos) / 1_000_000_000f > LEVEL_TIMEOUT_SECONDS)
            0f
        else
            level
        val timeSeconds = (now - startedNanos) / 1_000_000_000f

        val idle = effectiveLevel <= 0f
        var unsettled = false
        for (i in 0 until BAR_COUNT) {
            val target = if (idle)
                WaveformEnvelope.idleTarget(i, BAR_COUNT, timeSeconds)
            else
                WaveformEnvelope.target(effectiveLevel, i, BAR_COUNT, timeSeconds)
            if (animate) {
                if (idle) {
                    barLevels[i] = target
                } else {
                    barLevels[i] = WaveformEnvelope.advance(barLevels[i], target, dt)
                    if (Math.abs(barLevels[i] - target) > 0.002f) unsettled = true
                }
            } else {
                barLevels[i] = target
            }
        }

        drawBars(canvas, w, h)

        if (!animate) return
        if (idle) {
            postInvalidateDelayed(IDLE_FRAME_DELAY_MS)
        } else if (unsettled) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawBars(canvas: Canvas, w: Int, h: Int) {
        val unit = w / (BAR_COUNT + (BAR_COUNT - 1) * GAP_RATIO)
        val barWidth = maxOf(1f, unit)
        val gap = barWidth * GAP_RATIO
        val radius = barWidth / 2f
        val rowWidth = BAR_COUNT * barWidth + (BAR_COUNT - 1) * gap
        val start = (w - rowWidth) / 2f
        val minHeight = WaveformEnvelope.minBarHeight(barWidth, h.toFloat())
        val maxHeight = h * MAX_BAR_HEIGHT_FRACTION
        val centerY = h / 2f

        paint.color = barColor
        for (i in 0 until BAR_COUNT) {
            val amplitude = maxOf(0f, minOf(1f, barLevels[i]))
            val height = minHeight + (maxHeight - minHeight) * amplitude
            val left = start + i * (barWidth + gap)
            val top = centerY - height / 2f
            barRect.set(left, top, left + barWidth, top + height)

            val weight = WaveformEnvelope.weight(i, BAR_COUNT)
            paint.alpha = 255 - ((1f - weight) * 70f).toInt()
            canvas.drawRoundRect(barRect, radius, radius, paint)
        }
        paint.alpha = 255
    }

    private fun animationsAllowed(): Boolean {
        if (!ValueAnimator.areAnimatorsEnabled()) return false
        try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                as AccessibilityManager?
            return am == null || !am.isTouchExplorationEnabled
        } catch (t: Throwable) {
            return true
        }
    }

    companion object {
        private const val BAR_COUNT = WaveformEnvelope.BAR_COUNT
        private const val MAX_BAR_HEIGHT_FRACTION = 0.92f

        /** Gap as a fraction of the bar width; slimmer gaps keep the bars thick
         * enough to read as a wave (not dots) in the 56 dp pill. */
        private const val GAP_RATIO = 0.65f

        /** How long a level is trusted before the wave falls back to silence. */
        private const val LEVEL_TIMEOUT_SECONDS = 0.4f
        private const val MAX_FRAME_SECONDS = 0.05f

        /** Idle breathing is slow, so it redraws at ~20 fps instead of every frame. */
        private const val IDLE_FRAME_DELAY_MS = 50L
    }
}
