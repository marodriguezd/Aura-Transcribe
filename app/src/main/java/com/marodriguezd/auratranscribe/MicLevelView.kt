package com.marodriguezd.auratranscribe

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.android.material.color.MaterialColors

class MicLevelView : View {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var current = 0f
    private var target = 0f
    private var baseColor = Color.WHITE
    private var animator: ValueAnimator? = null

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

        baseColor = MaterialColors.getColor(
            this,
            androidx.appcompat.R.attr.colorPrimary, Color.WHITE
        )
        paint.color = baseColor
    }

    fun setColor(color: Int) {
        baseColor = color
        paint.color = color
        invalidate()
    }

    fun setLevel(levelIn: Float) {
        var level = levelIn
        if (level < 0f) level = 0f
        if (level > 1f) level = 1f
        if (level == target && Math.abs(current - target) < 0.0001f) return
        target = level

        var anim = animator
        if (anim == null) {
            anim = ValueAnimator()
            anim.duration = 60
            anim.addUpdateListener { a ->
                current = a.animatedValue as Float
                invalidate()
            }
            animator = anim
        } else {
            anim.cancel()
        }
        anim.setFloatValues(current, target)
        anim.start()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        val anim = animator
        if (anim != null && anim.isRunning) anim.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val cy = height / 2f
        val min = minOf(width, height) / 2f
        val base = min * 0.42f
        val extra = min * 0.28f * current
        val r = base + extra

        val alphaInner = (45 + 90 * current).toInt()

        paint.color = baseColor
        paint.alpha = alphaInner
        canvas.drawCircle(cx, cy, r, paint)

        val alphaOuter = (16 + 40 * current).toInt()

        paint.alpha = alphaOuter
        canvas.drawCircle(cx, cy, r * 1.25f, paint)
    }
}
