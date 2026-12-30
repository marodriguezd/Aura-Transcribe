package com.marodriguezd.auratranscribe

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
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
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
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
 * is a MaterialShapeDrawable by construction (cards, fields,
 * chips) cannot wear this class and take the same curve through
 * `AuraLameCornerTreatment` on their shape models instead
 * (AuraLameShapes.kt) or keep §4.3's rounded approximation at
 * the same spans, in styles.xml. Two seats the shape model
 * cannot serve wear this drawable itself, with their widget's
 * own shape annulled: the disclosure consent button, whose
 * 24 dp span overlaps its ~40 dp height inside Material's
 * path provider (R-11), and the guide dialog's window panel
 * (N-03) — see the factories below.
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

        // The file-transcription result card's factory (§3.12)
        // was retired in wave 8: the screen migrated to Compose
        // (Fase B) and its card wears the Compose shape now, so
        // the drawable keeps only the guide seat below.

        /** The restricted-settings guide's step badge (§3.18):
         * AuraSquircleBadge (10 dp equivalent, n = 3.6) in
         * primaryContainer. */
        fun guideStepBadge(context: Context): AuraSquircleDrawable = AuraSquircleDrawable(
            dp(context, 15f), dp(context, 15f), 3.6f,
            color(context, R.color.aura_primary_container),
        )

        /**
         * The disclosure consent button's background (§3.16,
         * Neon re-audit nº 3, R-11): the house primary button
         * painted by this drawable instead of the seat's
         * MaterialShapeDrawable. The shape-model route
         * (AuraLameShapes.applyButton) cannot serve a seat this
         * short: at a 24 dp span on a ~40 dp-high button the
         * adjacent corners overlap, Material's path provider
         * folds the negative-length vertical edges into an
         * overlapped path it unions back, and the render came
         * out a near-circular arc with a straight stroke spur
         * at both vertical edges. Here the one closed path is
         * built per axis with the span capped at half the seat
         * — the Compose shape's own rule — so no edge can ever
         * reverse. The states mirror Widget.Aura.Button's own
         * registers: the affirmative fill steps (default,
         * pressed, disabled) from the same colour resources the
         * style's tint selector names, under the §1.1
         * affirmative hairline (mint 36 % → mint-green 14 %),
         * and the press ripple keeps the colour the button
         * itself resolved from its style, clipped to the curve
         * by a mask instance. One drawable instance per state:
         * an instance carries one bounds and one fill.
         */
        fun primaryButtonBackground(
            context: Context,
            rippleColor: ColorStateList?,
        ): Drawable {
            val span = dp(context, 24f)
            val hairline = listOf(0x5CA5D48B.toInt(), 0x2485D7AE.toInt())
            val width = dp(context, 1f)
            fun seat(fillRes: Int) = AuraSquircleDrawable(
                span, span, 3.7f,
                color(context, fillRes), hairline, width,
            )
            val states = StateListDrawable()
            states.addState(
                intArrayOf(-android.R.attr.state_enabled),
                seat(R.color.aura_action_affirmative_disabled),
            )
            states.addState(
                intArrayOf(android.R.attr.state_pressed),
                seat(R.color.aura_action_affirmative_pressed),
            )
            states.addState(
                intArrayOf(),
                seat(R.color.aura_action_affirmative),
            )
            val mask = AuraSquircleDrawable(span, span, 3.7f, Color.WHITE)
            val ripple = rippleColor ?: ColorStateList.valueOf(
                color(context, R.color.aura_on_action_affirmative)
            )
            return RippleDrawable(ripple, states, mask)
        }

        /**
         * The restricted-settings guide's dialog panel (§3.18,
         * Neon re-audit nº 3, N-03): the AlertDialog window
         * background as this drawable at AuraSquircleLarge
         * (38 dp span, n = 3.8), replacing the theme panel's
         * circular 26 dp arc. The fill is the MonolithFloating
         * tier colour and the hairline its §2.2 gradient —
         * three stops in the dark scheme, two in the light —
         * resolved for the context's own night mode.
         */
        fun dialogPanel(context: Context): AuraSquircleDrawable {
            val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val hairline = if (night) {
                listOf(0x42D8EFE2.toInt(), 0x1F85D7AE.toInt(), 0x12E2F4EC.toInt())
            } else {
                listOf(0xE6FFFFFF.toInt(), 0xFFB9CBC0.toInt())
            }
            val span = dp(context, 38f)
            return AuraSquircleDrawable(
                span, span, 3.8f,
                color(context, R.color.aura_monolith_floating),
                hairline, dp(context, 1f),
            )
        }
    }
}
