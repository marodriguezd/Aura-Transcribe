package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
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
 * Lamé superellipse instead of a circle — the corners are fuller,
 * the straights longer (LENGUAJE.md §1.4/§2.3: the one geometry
 * of the Verdigrís Acústico language; Miguel's standing note that
 * clickables are exact squircles, never pills or circles).
 *
 * The curve is the design's single formula: each corner quadrant
 * is sampled at [ARC_SEGMENTS] points mapping the circle point
 * through the power `2/n`, where `n` is the corner's Lamé
 * exponent (§2.3 fixes `n` per token, in the 3.1–3.8 band). The
 * corner span is clamped to half the short side, exactly like a
 * rounded rect (§2.3's «capado a min/2»): a 48 dp-tall key with a
 * 24 dp span is a true squircle at its limit, not a stadium.
 *
 * Implemented on the plain Compose `Path` API on purpose. The
 * finesse audit (2026-12-23, D4) weighed replacing it with
 * `androidx.graphics:graphics-shapes` and the maintainer kept
 * this shape: graphics-shapes' corner smoothing is a different
 * curve family, and the bar episode of the similarity pass
 * proved curve families read differently on screen.
 *
 * The default exponent stays the shipped exponent 4 for the
 * seats that construct this shape ad hoc without a §2.3 token.
 * Every named token below passes its §2.3 exponent explicitly,
 * and the bubble pill's chamber shapes — the one family that
 * used to ride on the default — pass the seed's per-piece
 * exponents the same way (SEMILLA-BURBUJA §2/§4.1; audit D-34).
 */
class AuraSquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
    val exponent: Float = DEFAULT_EXPONENT,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(cornerRadius: Dp, exponent: Float = DEFAULT_EXPONENT) : this(
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
        CornerSize(cornerRadius),
        exponent,
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = AuraSquircleShape(topStart, topEnd, bottomEnd, bottomStart, exponent)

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
            bottomEnd == other.bottomEnd && bottomStart == other.bottomStart &&
            exponent == other.exponent

    override fun hashCode(): Int =
        listOf(topStart, topEnd, bottomEnd, bottomStart, exponent).hashCode()

    override fun toString(): String =
        "AuraSquircleShape($topStart, $topEnd, $bottomEnd, $bottomStart, n=$exponent)"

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
     * sample maps the circle point through the superellipse power
     * `2/n`, which pulls the arc's midpoint outward along the
     * diagonal — the visible difference from a circular corner.
     */
    private fun cornerArc(path: Path, centerX: Float, centerY: Float, fromDeg: Float, radius: Float) {
        val power = 2f / exponent
        for (step in 1..ARC_SEGMENTS) {
            val theta = Math.toRadians((fromDeg + 90f * step / ARC_SEGMENTS).toDouble())
            val cos = Math.cos(theta).toFloat()
            val sin = Math.sin(theta).toFloat()
            path.lineTo(
                centerX + radius * sign(cos) * abs(cos).pow(power),
                centerY + radius * sign(sin) * abs(sin).pow(power),
            )
        }
    }

    companion object {
        /** The shipped curve's exponent (2/n = 0.5), kept as the
         * default for the seats §2.3 assigns no token yet. */
        const val DEFAULT_EXPONENT: Float = 4f

        /** Samples per corner quadrant (§2.3: 12). */
        const val ARC_SEGMENTS: Int = 12
    }
}

// The §2.3 token scale. Each token is declared with its quadrant
// semi-axes (the corner span this shape consumes) and its Lamé
// exponent; the design's «radio equivalente» is the visual radius
// the pair produces and is noted per token. Spans cap at half the
// short side in createOutline, per the table's own note.

/** The Home hero chamber's outer squircle (28 dp equiv., §2.3). */
val AuraSquircleHero: AuraSquircleShape = AuraSquircleShape(58.dp, 3.8f)

/** The Home hero chamber's well (100×100 dp seat at the 8 dp
 * inset, n = 3.6; the span caps at half the seat, §2.3). */
val AuraSquircleHeroWell: AuraSquircleShape = AuraSquircleShape(58.dp, 3.6f)

/** The expanded card's acoustic header well (220×48 dp seat,
 * 22 dp equiv., n = 3.6; §2.3's CardExp row). */
val AuraSquircleCardWell: AuraSquircleShape = AuraSquircleShape(22.dp, 3.6f)

/** The mini-bubble's well (33×33 dp seat at the 3.5 dp inset,
 * n = 3.5; the span caps at half the seat, §2.3's Chip row). */
val AuraSquircleChipWell: AuraSquircleShape = AuraSquircleShape(18.dp, 3.5f)

/** Cards, dialogs, the Recognize panel, the IME sheet (26 dp). */
val AuraSquircleLarge: AuraSquircleShape = AuraSquircleShape(38.dp, 3.8f)

/**
 * The floating bar's corner (24 dp equiv.): since the Verdigrís
 * Acústico language (§2.3, §3.1) the bar wears the house Lamé
 * curve like every other touchable — the circular
 * `RoundedCornerShape(24.dp)` the similarity pass (SIM-3,
 * 2026-12-19) measured against Mountain is superseded by the
 * closed design, whose §6 admits no circular touchable.
 */
val AuraSquircleBar: AuraSquircleShape = AuraSquircleShape(32.dp, 3.8f)

/** The IME record tile, 84 dp seat (22 dp equiv.). */
val AuraSquircleRecord: AuraSquircleShape = AuraSquircleShape(42.dp, 3.6f)

/** The IME discard tile, 72 dp seat (22 dp equiv.). */
val AuraSquircleRecordDiscard: AuraSquircleShape = AuraSquircleShape(36.dp, 3.5f)

/** The bubble's expanded card (22 dp equiv.; consumed in wave 4). */
val AuraSquircleCardExp: AuraSquircleShape = AuraSquircleShape(34.dp, 3.8f)

/** The bar's selected block (20 dp equiv.). */
val AuraSquircleBlock: AuraSquircleShape = AuraSquircleShape(28.dp, 3.7f)

/** Inner cards, the segmented row, the mic test (18 dp equiv.). */
val AuraSquircleMedium: AuraSquircleShape = AuraSquircleShape(26.dp, 3.7f)

/** The bubble at rest / delivered (16 dp equiv.; wave 4). */
val AuraSquircleBubble: AuraSquircleShape = AuraSquircleShape(28.dp, 3.8f)

/** The bubble's active capsule (24 dp). */
val AuraSquircleCapsule: AuraSquircleShape = AuraSquircleShape(24.dp, 3.2f)

/** The subtitle strip (18 dp equiv., n = 3.6): §2.3's Capsule
 * row gives the strip its own measures, apart from the bubble
 * capsule's 24 dp / 3.2f (§3.10). */
val AuraSquircleCaption: AuraSquircleShape = AuraSquircleShape(18.dp, 3.6f)

/** Buttons, 48 dp tiles, search fields, text fields, IME keys
 * (16 dp equiv.; 14 dp on the 48×48 seat, by the same span). */
val AuraSquircleSmall: AuraSquircleShape = AuraSquircleShape(24.dp, 3.7f)

/** The pressed-state morph of the buttons (12 dp equiv.). */
val AuraSquirclePressed: AuraSquircleShape = AuraSquircleShape(18.dp, 3.6f)

/** Chips, term chips, glyph chips, the switch track (12 dp). */
val AuraSquircleChip: AuraSquircleShape = AuraSquircleShape(18.dp, 3.6f)

/** The «local» badge, status pills, the switch thumb (10 dp). */
val AuraSquircleBadge: AuraSquircleShape = AuraSquircleShape(15.dp, 3.6f)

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
    extraSmall = AuraSquircleShape(4.dp, 3.6f),
    small = AuraSquircleShape(8.dp, 3.6f),
    medium = AuraSquircleShape(12.dp, 3.6f),
    large = AuraSquircleSmall,
    extraLarge = AuraSquircleShape(28.dp, 3.8f),
)
