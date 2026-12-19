package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The tinted-glass recipe of the visual phase (DV-2, decided
 * 2026-12-18: «Receta 2 · Cristal tintado»), as tokens. One recipe for
 * every surface — activity, overlay and IME alike; only the blur
 * mechanism behind the tint varies by window kind
 * ([GlassBlurPolicy]), never the paint.
 *
 * The recipe, from the approved board `dv2-2`: the house slate-green
 * tint dominates (#1A1B23 — exactly [SurfaceContainerLowDark], so the
 * component resolves its tint from the colour scheme and the light
 * scheme derives its own, per DV-5's derived-light decision), the
 * opacity is medium-high so whatever sits behind the glass is only a
 * suggestion at the edges, corners are squircle at 24–28 dp, the edge
 * is a subtle 1 dp hairline, and a soft sheen falls from the top.
 * Text on the glass is the scheme's `onSurface` (#ECE8E5 on dark).
 */
object AuraGlass {

    /** Corner radius of the glass furniture (board range 24–28 dp). */
    val CornerRadius: Dp = 26.dp

    /** The subtle edge of the board recipe: 1 dp, always. */
    val EdgeWidth: Dp = 1.dp

    /**
     * Alpha of the edge hairline, taken over the scheme's
     * `onSurface`: a light line on the dark glass, a dark line on the
     * derived light glass — one token, correct in both themes.
     */
    const val EDGE_ALPHA: Float = 0.16f

    /** Alpha of the top sheen where it enters the glass. */
    const val HIGHLIGHT_ALPHA: Float = 0.10f

    /** How far down the surface the top sheen fades out. */
    const val HIGHLIGHT_FRACTION: Float = 0.45f

    /**
     * The «blur medio» of the recipe, as the radius handed to the
     * platform's blur-behind when [GlassBlurPolicy] selects it. With
     * the tint at [GlassStrength.Standard] opacity on top, this is
     * what makes the background a suggestion rather than a picture.
     */
    const val BLUR_BEHIND_RADIUS_DP: Float = 24f
}

/**
 * The depth grammar of the large primary surfaces (the measured
 * gradient pair in [PrimaryGradientStart] and its kin), carried
 * over from the glass recipe: Mountain's primary surfaces have no
 * exterior halo — measured on its device captures, its glow
 * contributed +4–6 luminance over the background, i.e. nothing —
 * and their light lives inside: the kit's top sheen
 * ([AuraGlass.HIGHLIGHT_ALPHA] falling by
 * [AuraGlass.HIGHLIGHT_FRACTION]), an [AuraGlass.EdgeWidth] edge
 * in the dark-green register of [PrimaryGradientContent], and a
 * soft inner shadow pooled at the foot. These are the alphas of
 * the two overlays the sheen does not cover.
 */
object AuraPrimarySurface {

    /** Alpha of the 1 dp edge, taken over [PrimaryGradientContent]. */
    const val EDGE_ALPHA: Float = 0.28f

    /** Alpha of the inner shadow where it pools at the foot. */
    const val FOOT_SHADOW_ALPHA: Float = 0.16f

    /** How far down the surface the foot shadow starts rising. */
    const val FOOT_SHADOW_START: Float = 0.62f
}

/**
 * How much of what sits behind the glass shows through the tint.
 * [Standard] is the decided recipe; the neighbours exist so a
 * surface can ask for a quieter or a more private glass without
 * inventing its own alpha (the subtitle strip and the IME panel are
 * the expected consumers, in their own passes).
 */
enum class GlassStrength(val tintAlpha: Float) {
    Subtle(0.74f),
    Standard(0.84f),
    Strong(0.93f),
}
