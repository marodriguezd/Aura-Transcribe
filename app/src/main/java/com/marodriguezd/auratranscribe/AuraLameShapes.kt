package com.marodriguezd.auratranscribe

import android.content.Context
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.CornerTreatment
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.shape.ShapePath
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * The Lamé corner for the classic seats whose background is a
 * MaterialShapeDrawable by construction (LENGUAJE.md §4.3):
 * a plain [AuraSquircleDrawable] cannot be their background —
 * the widget paints its own shape drawable, with the tint state
 * lists, the hairline stroke and the ripple living on it — so
 * the curve enters through the shape itself, as a custom
 * [CornerTreatment] on the seat's ShapeAppearanceModel. Only
 * the corner geometry changes; everything else the widget
 * paints (fills, strokes, states) is untouched.
 *
 * The sampling is the house curve's own (AuraSquircleShape /
 * AuraSquircleDrawable): each corner quadrant is the Lamé arc
 * around its centre, sampled at 12 points mapping the circle
 * point through the power `2/n`. The frame mirrors
 * RoundedCornerTreatment's exactly — same reset, the arc's box
 * replaced by the sampled quadrant — so the delegate that
 * rotates and translates each corner treats it identically.
 * The `radius` the model hands in is the quadrant semi-axis
 * (the span the Compose tokens declare), not the design's
 * equivalent radius.
 */
class AuraLameCornerTreatment(
    private val exponent: Float,
) : CornerTreatment() {

    override fun getCornerPath(
        shapePath: ShapePath,
        angle: Float,
        interpolation: Float,
        radius: Float,
    ) {
        val r = radius * interpolation
        shapePath.reset(0f, r, 180f, 180f - angle)
        val power = 2f / exponent
        for (step in 1..ARC_SEGMENTS) {
            val theta = Math.toRadians((180f + 90f * step / ARC_SEGMENTS).toDouble())
            val cos = Math.cos(theta).toFloat()
            val sin = Math.sin(theta).toFloat()
            shapePath.lineTo(
                r + r * sign(cos) * abs(cos).pow(power),
                r + r * sign(sin) * abs(sin).pow(power),
            )
        }
    }

    companion object {
        /** Samples per corner quadrant (§2.3: 12). */
        private const val ARC_SEGMENTS: Int = 12
    }
}

/**
 * The classic seats' Lamé models (§4.3, Neon re-audit nº 2
 * R-11), applied by the hosting activities at create time: the
 * styles keep their rounded shape appearances as the XML
 * fallback, and these models replace the corner family on the
 * seats themselves — buttons at AuraSquircleSmall (16 dp
 * equivalent, span 24 dp, n = 3.7), the snippets FAB at
 * AuraSquircleBubble (16 dp equivalent, span 28 dp,
 * n = 3.8), cards at AuraSquircleLarge (26 dp equivalent,
 * span 38 dp, n = 3.8).
 *
 * One seat left this mechanism at re-audit nº 3 (R-11): the
 * disclosure consent button. Its 24 dp span overlaps its
 * ~40 dp height (two spans exceed the seat's short axis), and
 * Material's path provider folds the resulting
 * negative-length vertical edges into an overlapped path it
 * unions back — the device render measured a near-circular
 * arc and a straight stroke spur at both vertical edges. That
 * seat wears AuraSquircleDrawable.primaryButtonBackground
 * instead, whose path caps each axis' span at half the seat.
 * The seats remaining here are accounted for against that
 * same threshold — a seat folds when its short axis falls
 * below two spans: every PostProcess button on applyButton
 * carries the 48 dp minHeight floor in its layout, exactly
 * twice the 24 dp span (a zero-length edge, the same exact
 * fit as the snippets FAB: 28 dp span on the standard 56 dp
 * seat), and the PostProcess cards on applyCard stand at
 * least 80 dp tall against the 76 dp two-span threshold
 * of their 38 dp span. Re-audit nº 4 (R-11) measured the
 * floor alone was not sufficient on the buttons: the
 * Material3 parent style insets the background drawable by
 * m3_btn_inset (4 dp, Material 1.14) top and bottom, so the
 * painted shape stood at 40 dp under the 48 dp view and
 * folded exactly as the disclosure seat had. The two Aura
 * button styles now zero those insets and carry the floor
 * themselves (styles.xml), so the drawable stands at the
 * full 48 dp the accounting above assumes — the disclosure
 * CTA, whose layout already zeroed its insets, measured
 * the full 48.21 dp clean on the same binary.
 */
object AuraLameShapes {

    private const val BUTTON_SPAN_DP: Float = 24f
    private const val BUTTON_EXPONENT: Float = 3.7f
    private const val FAB_SPAN_DP: Float = 28f
    private const val FAB_EXPONENT: Float = 3.8f
    private const val CARD_SPAN_DP: Float = 38f
    private const val CARD_EXPONENT: Float = 3.8f

    private fun model(context: Context, spanDp: Float, exponent: Float): ShapeAppearanceModel {
        val spanPx = spanDp * context.resources.displayMetrics.density
        return ShapeAppearanceModel.builder()
            .setAllCorners(AuraLameCornerTreatment(exponent))
            .setAllCornerSizes(spanPx)
            .build()
    }

    /** A `Widget.Aura.Button` / `.Secondary` seat (§3.15/§3.16). */
    fun applyButton(button: MaterialButton) {
        button.shapeAppearanceModel = model(button.context, BUTTON_SPAN_DP, BUTTON_EXPONENT)
    }

    /** The snippets FAB (§3.14). */
    fun applyFab(fab: FloatingActionButton) {
        fab.shapeAppearanceModel = model(fab.context, FAB_SPAN_DP, FAB_EXPONENT)
    }

    /** An `@style/AuraCard` seat (§3.15). */
    fun applyCard(card: MaterialCardView) {
        card.shapeAppearanceModel = model(card.context, CARD_SPAN_DP, CARD_EXPONENT)
    }
}
