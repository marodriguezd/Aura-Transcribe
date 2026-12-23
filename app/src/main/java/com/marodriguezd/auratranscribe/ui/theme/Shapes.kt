package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign

/**
 * The house squircle: a rounded rect whose corner arcs follow a
 * superellipse (exponent 4) instead of a circle — the corners are
 * fuller, the straights longer, which is the shape the visual
 * phase's boards specify for the glass furniture, the floating
 * bar's selected indicator and the IME keys («Squircle · 24–28 dp»
 * on board `dv2-2`; Miguel's standing note that the indicator must
 * be an exact squircle, not a pill).
 *
 * Implemented on the plain Compose `Path` API on purpose. The
 * finesse audit (2026-12-23, D4) weighed replacing it with
 * `androidx.graphics:graphics-shapes` — declarable in the version
 * catalogue since the 1.5.0 BOM — and the maintainer kept this
 * shape: the house invariant is the exact exponent-4 superellipse,
 * and graphics-shapes' corner smoothing is a different curve
 * family (the bar episode below proved curve families read
 * differently on screen). The corner arc is sampled at
 * [ARC_SEGMENTS] points,
 * which at UI sizes is indistinguishable from the true curve.
 *
 * The radius is clamped to half the short side, exactly like a
 * rounded rect: a 64×32 indicator with a 16 dp radius is a true
 * squircle, not a stadium.
 */
class AuraSquircleShape(private val cornerRadius: Dp) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = min(
            with(density) { cornerRadius.toPx() },
            min(size.width, size.height) / 2f,
        )
        return Outline.Generic(squirclePath(size, radius))
    }

    override fun equals(other: Any?): Boolean =
        other is AuraSquircleShape && other.cornerRadius == cornerRadius

    override fun hashCode(): Int = cornerRadius.hashCode()

    override fun toString(): String = "AuraSquircleShape(cornerRadius=$cornerRadius)"

    private fun squirclePath(size: Size, radius: Float): Path {
        val width = size.width
        val height = size.height
        val path = Path()
        if (radius <= 0f) {
            path.addRect(size.toRect())
            return path
        }
        path.moveTo(radius, 0f)
        path.lineTo(width - radius, 0f)
        cornerArc(path, centerX = width - radius, centerY = radius, fromDeg = -90f, radius = radius)
        path.lineTo(width, height - radius)
        cornerArc(path, centerX = width - radius, centerY = height - radius, fromDeg = 0f, radius = radius)
        path.lineTo(radius, height)
        cornerArc(path, centerX = radius, centerY = height - radius, fromDeg = 90f, radius = radius)
        path.lineTo(0f, radius)
        cornerArc(path, centerX = radius, centerY = radius, fromDeg = 180f, radius = radius)
        path.close()
        return path
    }

    /**
     * Appends one corner arc starting at angle [fromDeg] (degrees,
     * screen coordinates: 0° = +x, 90° = +y) and sweeping 90°. Each
     * sample maps the circle point through the superellipse power,
     * which pulls the arc's midpoint outward along the diagonal —
     * the visible difference from a circular corner.
     */
    private fun cornerArc(path: Path, centerX: Float, centerY: Float, fromDeg: Float, radius: Float) {
        for (step in 1..ARC_SEGMENTS) {
            val theta = Math.toRadians((fromDeg + 90f * step / ARC_SEGMENTS).toDouble())
            val cos = Math.cos(theta).toFloat()
            val sin = Math.sin(theta).toFloat()
            path.lineTo(
                centerX + radius * sign(cos) * abs(cos).pow(SUPERELLIPSE_EXPONENT),
                centerY + radius * sign(sin) * abs(sin).pow(SUPERELLIPSE_EXPONENT),
            )
        }
    }

    private companion object {
        /** 2/n for the exponent-4 superellipse. */
        const val SUPERELLIPSE_EXPONENT: Float = 0.5f
        const val ARC_SEGMENTS: Int = 12
    }
}

/** The glass furniture's squircle (board range 24–28 dp). */
val AuraSquircleLarge: AuraSquircleShape = AuraSquircleShape(AuraGlass.CornerRadius)

/**
 * The floating bar's corner — the one place the bar leaves the
 * house squircle. Mountain's bar, measured on its closing captures
 * (2026-12-19, similarity pass SIM-3), rounds its corners as a true
 * circular arc: a least-squares fit over the corner profile lands
 * on R = 64 px ≈ 24,4 dp with a mean squared error of 2,8 px²,
 * where the exponent-4 superellipse fit is far off (62). The
 * squircle's fuller corner is also why Aura's 26 dp squircle read
 * *less* round than Mountain's smaller circle: its straights run
 * longer and the turn concentrates at the diagonal. The bar's
 * shape is therefore a circular [RoundedCornerShape] at the
 * measured radius; the rest of the furniture — and the bar's own
 * selected block, [AuraSquircleBlock] — keeps the squircle.
 */
val AuraBarShape: Shape = RoundedCornerShape(24.dp)

/** Cards and panels inside the glass line. */
val AuraSquircleMedium: AuraSquircleShape = AuraSquircleShape(18.dp)

/**
 * The bottom bar's selected block: Mountain's bar, measured on
 * its real captures (2026-12-19), rounds its 57 dp-tall selected
 * block at ≈21 dp; the house squircle at 20 dp is that corner in
 * the house's own shape language (Miguel's standing note: the
 * selected marker is an exact squircle, never a pill).
 */
val AuraSquircleBlock: AuraSquircleShape = AuraSquircleShape(20.dp)

/** Buttons, chips, keys and small markers (the kit's buttons and
 * chips, the IME keys, the context selector's segment, the term
 * chips): half the short side of a 32 dp-tall key, so the shape
 * is a true squircle there. Since the visual correction pass
 * (2026-12-19) this is the shape every ordinary clickable wears
 * — the house has no capsule buttons. */
val AuraSquircleSmall: AuraSquircleShape = AuraSquircleShape(16.dp)

/**
 * The house shape scale, declared on the theme (finesse pass,
 * 2026-12-23): until now AuraTheme carried no `Shapes`, so every
 * stock-shaped surface — above all the `AlertDialog` corners —
 * wore Material's circular defaults while the furniture wore the
 * squircle. The scale keeps the stock radii (4/8/12/16/28) and
 * changes only the curve family, so a dialog's size is untouched
 * and its corner joins the house. `large` is the kit's small
 * squircle itself, the one buttons and chips wear.
 */
val AuraShapes: androidx.compose.material3.Shapes = androidx.compose.material3.Shapes(
    extraSmall = AuraSquircleShape(4.dp),
    small = AuraSquircleShape(8.dp),
    medium = AuraSquircleShape(12.dp),
    large = AuraSquircleSmall,
    extraLarge = AuraSquircleShape(28.dp),
)
