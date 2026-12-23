package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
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
class AuraSquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(cornerRadius: Dp) : this(
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = AuraSquircleShape(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val cap = min(size.width, size.height) / 2f
        return Outline.Generic(
            squirclePath(
                size,
                min(topStart, cap),
                min(topEnd, cap),
                min(bottomEnd, cap),
                min(bottomStart, cap),
            )
        )
    }

    override fun equals(other: Any?): Boolean =
        other is AuraSquircleShape &&
            topStart == other.topStart && topEnd == other.topEnd &&
            bottomEnd == other.bottomEnd && bottomStart == other.bottomStart

    override fun hashCode(): Int =
        listOf(topStart, topEnd, bottomEnd, bottomStart).hashCode()

    override fun toString(): String =
        "AuraSquircleShape($topStart, $topEnd, $bottomEnd, $bottomStart)"

    private fun squirclePath(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
    ): Path {
        val width = size.width
        val height = size.height
        val path = Path()
        path.moveTo(topStart, 0f)
        path.lineTo(width - topEnd, 0f)
        cornerArc(path, centerX = width - topEnd, centerY = topEnd, fromDeg = -90f, radius = topEnd)
        path.lineTo(width, height - bottomEnd)
        cornerArc(path, centerX = width - bottomEnd, centerY = height - bottomEnd, fromDeg = 0f, radius = bottomEnd)
        path.lineTo(bottomStart, height)
        cornerArc(path, centerX = bottomStart, centerY = height - bottomStart, fromDeg = 90f, radius = bottomStart)
        path.lineTo(0f, topStart)
        cornerArc(path, centerX = topStart, centerY = topStart, fromDeg = 180f, radius = topStart)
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
 * The chips' own squircle (finesse pass, 2026-12-23, D5): at
 * 16 dp on a 32 dp-tall chip the radius sat exactly on the
 * capsule boundary — the superellipse kept its straights, but
 * the seat was the limit case, the same one Mountain's pass
 * corrected in its chips. Chips now wear 12 dp, clear of the
 * boundary; buttons and IME keys keep the small squircle (16)
 * on their taller seats.
 */
val AuraSquircleChip: AuraSquircleShape = AuraSquircleShape(12.dp)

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
