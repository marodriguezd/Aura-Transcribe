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
 *
 * The tint has two finishes, split by seat (the similarity pass,
 * 2026-12-19, deciding the polish audit's parked I4): the recipe
 * above is the *floating* finish — bar, dialogs, panels and the
 * window surfaces, where something real sits behind the tint. In
 * flow, the same component paints the *flat* register: the tint
 * token itself as an opaque tonal step, no hairline and no sheen,
 * which is Mountain's measured in-flow language (its cards are
 * #1A1B23 flat, separated by tone alone). One tint, two depths;
 * the finish is the surface's seat, never a per-screen choice.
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
     * The floating bar's own light, measured on Mountain's closing
     * captures (2026-12-19, similarity pass SIM-3): Mountain's bar
     * body is uniform — no sheen gradient at all (its top/mid/bottom
     * lanes measure within 0,3 luminance of each other) — and its
     * edge line sits only ≈ +4 luminance over the body, where the
     * recipe's [EDGE_ALPHA] composes to ≈ +30. The bar therefore
     * asks the kit for no sheen and this faint edge; every other
     * surface keeps the recipe values, and the fallback tint chain
     * (no backdrop) carries the same light, since both live in the
     * shared paint.
     */
    const val BAR_HIGHLIGHT_ALPHA: Float = 0f

    /** The bar's edge alpha; see [BAR_HIGHLIGHT_ALPHA]. */
    const val BAR_EDGE_ALPHA: Float = 0.03f

    /**
     * The «blur medio» of the recipe, as the radius handed to the
     * platform's blur-behind when [GlassBlurPolicy] selects it. With
     * the tint at [GlassStrength.Standard] opacity on top, this is
     * what makes the background a suggestion rather than a picture.
     */
    const val BLUR_BEHIND_RADIUS_DP: Float = 24f

    /**
     * The first SDK whose platform renders the intra-window
     * backdrop capture (the `RenderEffect` chain the backdrop mode
     * drives): the same API 31 floor as
     * [GlassBlurPolicy.CROSS_WINDOW_BLUR_MIN_SDK] on the window
     * route, for the same platform reason. Below it, a surface in
     * backdrop mode paints the tint alone — the fallback is the
     * pre-P1 rendering, not a fake blur.
     */
    const val BACKDROP_MIN_SDK: Int = 31

    /**
     * The grain of the backdrop mode, as Haze's noise factor.
     * Mountain's frosted bodies measure a fine grain over the blur
     * (the polish audit's sheet patches: pixel sd ≈ 12 on empty
     * areas); the noise is what keeps a blurred flat field from
     * banding. The factor is the library's own default, taken as a
     * house token so the recipe states it instead of inheriting it
     * silently.
     */
    const val BACKDROP_NOISE_FACTOR: Float = 0.15f

    /**
     * Whether a surface in backdrop mode paints a captured,
     * blurred background: only when a root provided a source to
     * capture ([LocalGlassBackdrop]) and the platform renders the
     * capture. Pure, so the gate is a JVM test
     * (`GlassBackdropGateTest`), not a hope; the composable reads
     * the platform SDK once and asks here.
     */
    fun backdropRenders(sourcePresent: Boolean, sdkInt: Int): Boolean =
        sourcePresent && sdkInt >= BACKDROP_MIN_SDK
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

    /**
     * Diameter of the Home hero. Mountain's focal ring measures
     * ≈ 57 % of its screen's width on the maintainer's captures;
     * at the A059's 411 dp that proportion is ≈ 236 dp, and the
     * hero takes the scale step below it so the ring keeps air
     * inside the destinations' 16 dp side padding.
     */
    val HERO_DIAMETER: Dp = 232.dp

    /**
     * The width of the gradient's band on the hero ring:
     * Mountain's ring stroke measures ≈ 4 % of its diameter
     * (26 px of 621 on the captures), which at this diameter
     * is the same 10 dp step.
     */
    val HERO_RING_WIDTH: Dp = 10.dp

    /**
     * The Aura mark inside the ring: half the interior diameter
     * (232 − 2 × 10 = 212), so the mark reads as the ring's
     * readout, not a glyph floating in it.
     */
    val HERO_MARK_SIZE: Dp = 104.dp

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
