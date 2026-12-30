package com.marodriguezd.auratranscribe

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign

/**
 * The Lamé squircle as a classic-view background: the same curve
 * the Compose half draws with `AuraSquircleShape` (LENGUAJE.md
 * §2.3/§4.3) — each corner quadrant sampled at 12 points mapping
 * the circle point through the power `2/n` — painted on a Canvas
 * for the classic seats a plain Drawable can serve. The corner
 * spans are the quadrant semi-axes of §2.3's tokens, exactly as
 * the Compose shape consumes them (the design's per-surface
 * numbers in §3 are the tokens' equivalent radii; each factory
 * below names its token).
 *
 * The fill is a flat colour; the optional border is a 1 dp
 * hairline, solid or a vertical gradient of the given stops,
 * inset so it paints inside the bounds. Widgets whose background
 * is a MaterialShapeDrawable by construction (buttons, cards,
 * dialogs, fields, chips) cannot wear this class — §4.3 gives
 * them the rounded approximation at the same spans, in styles.xml.
 */
class AuraSquircleDrawable(
    private val spanXPx: Float,
    private val spanYPx: Float,
    private val exponent: Float,
    @ColorInt fillColor: Int,
    private val borderColors: List<Int> = emptyList(),
    private val borderWidthPx: Float = 0f,
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
    }
    private var fillPath = Path()
    private var borderPath = Path()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        fillPath = buildPath(RectF(bounds), spanXPx, spanYPx)
        if (borderColors.isNotEmpty() && borderWidthPx > 0f) {
            val half = borderWidthPx / 2f
            val inset = RectF(
                bounds.left + half, bounds.top + half,
                bounds.right - half, bounds.bottom - half,
            )
            borderPath = buildPath(inset, spanXPx, spanYPx)
            borderPaint.shader = if (borderColors.size == 1) {
                null
            } else {
                LinearGradient(
                    0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
                    borderColors.toIntArray(), null, Shader.TileMode.CLAMP,
                )
            }
            if (borderColors.size == 1) borderPaint.color = borderColors[0]
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(fillPath, fillPaint)
        if (borderColors.isNotEmpty() && borderWidthPx > 0f) {
            canvas.drawPath(borderPath, borderPaint)
        }
    }

    override fun getOutline(outline: Outline) {
        // The file surface clips its result view to the outline;
        // keep the clip the painted curve (the circular
        // approximation below API 30, which lacks setConvexPath).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            outline.setConvexPath(fillPath)
        } else {
            outline.setRoundRect(bounds, min(spanXPx, spanYPx))
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        borderPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Drawable opacity is derived from the fill colour")
    override fun getOpacity(): Int =
        if (fillPaint.alpha == 255) PixelFormat.OPAQUE else PixelFormat.TRANSLUCENT

    private fun buildPath(rect: RectF, spanX: Float, spanY: Float): Path {
        val rx = min(spanX, rect.width() / 2f)
        val ry = min(spanY, rect.height() / 2f)
        val path = Path()
        path.moveTo(rect.left + rx, rect.top)
        path.lineTo(rect.right - rx, rect.top)
        corner(path, rect.right - rx, rect.top + ry, -90f, rx, ry)
        path.lineTo(rect.right, rect.bottom - ry)
        corner(path, rect.right - rx, rect.bottom - ry, 0f, rx, ry)
        path.lineTo(rect.left + rx, rect.bottom)
        corner(path, rect.left + rx, rect.bottom - ry, 90f, rx, ry)
        path.lineTo(rect.left, rect.top + ry)
        corner(path, rect.left + rx, rect.top + ry, 180f, rx, ry)
        path.close()
        return path
    }

    /** One corner arc, sampled exactly as AuraSquircleShape's. */
    private fun corner(path: Path, cx: Float, cy: Float, fromDeg: Float, rx: Float, ry: Float) {
        val power = 2f / exponent
        for (step in 1..ARC_SEGMENTS) {
            val theta = Math.toRadians((fromDeg + 90f * step / ARC_SEGMENTS).toDouble())
            val cos = Math.cos(theta).toFloat()
            val sin = Math.sin(theta).toFloat()
            path.lineTo(
                cx + rx * sign(cos) * abs(cos).pow(power),
                cy + ry * sign(sin) * abs(sin).pow(power),
            )
        }
    }

    companion object {
        /** Samples per corner quadrant (§2.3: 12). */
        private const val ARC_SEGMENTS: Int = 12

        private fun dp(context: Context, value: Float): Float =
            value * context.resources.displayMetrics.density

        private fun color(context: Context, res: Int): Int =
            ContextCompat.getColor(context, res)

        /** The voice panel (§3.11, Fase A): AuraSquircleLarge
         * (26 dp equivalent, n = 3.8) in the overlay register of
         * MonolithFloating — the dark bezel in both schemes,
         * because the panel floats over other apps. */
        fun voicePanel(context: Context): AuraSquircleDrawable = AuraSquircleDrawable(
            dp(context, 38f), dp(context, 38f), 3.8f,
            color(context, R.color.aura_floating_overlay),
        )

        /** The record well inside the voice panel (§3.11, Fase A):
         * AuraSquircleSmall (16 dp equivalent, n = 3.7) in the
         * acoustic well's invariant. */
        fun recordWell(context: Context): AuraSquircleDrawable = AuraSquircleDrawable(
            dp(context, 24f), dp(context, 24f), 3.7f,
            color(context, R.color.aura_well_surface),
        )

        /** The file-transcription result card (§3.12):
         * AuraSquircleCardExp's span (22 dp equivalent, n = 3.8)
         * in MonolithElevated with the outlineVariant hairline. */
        fun resultCard(context: Context): AuraSquircleDrawable = AuraSquircleDrawable(
            dp(context, 34f), dp(context, 34f), 3.8f,
            color(context, R.color.aura_monolith_elevated),
            listOf(color(context, R.color.aura_outline_variant)),
            dp(context, 1f),
        )

        /** The restricted-settings guide's step badge (§3.18):
         * AuraSquircleBadge (10 dp equivalent, n = 3.6) in
         * primaryContainer. */
        fun guideStepBadge(context: Context): AuraSquircleDrawable = AuraSquircleDrawable(
            dp(context, 15f), dp(context, 15f), 3.6f,
            color(context, R.color.aura_primary_container),
        )
    }
}
