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
 * **Retuned by the frosted-glass reference (spike 2, approved
 * 2026-12-25).** The paragraph above is the recipe as decided on
 * 2026-12-18; the maintainer's verdict on its rendering was that
 * the glass read as opaque, and the approved reference replaces
 * its quantities: the tint drops to the 35–42 % band by seat
 * ([GlassStrength]), the edge becomes a 1 dp gradient of light
 * (lip 30–40 % falling to 8–14 %), the sheen becomes the matte
 * veil [VEIL_COLOR] at 9–14 %, the backdrop grain drops to
 * 3,4–3,8 % and the backdrop blur takes a radius per seat
 * (24/26/28 dp). What the reference keeps from `dv2-2` is the
 * material's grammar — one recipe, squircle corners, the tint
 * token from the scheme — and the two finishes below.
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
     * Alpha of the edge's top lip, taken over the scheme's
     * `onSurface`: a light line on the dark glass, a dark line on the
     * derived light glass — one token, correct in both themes. The
     * edge is a vertical gradient, not a hairline of one alpha: the
     * lip carries this alpha and it falls to
     * [EDGE_ALPHA] × [EDGE_FALLOFF] at the base (the approved
     * frosted-glass reference, spike 2 of 2026-12-25: lip 30–40 %,
     * base 8–14 %).
     */
    const val EDGE_ALPHA: Float = 0.35f

    /** How much of the edge's lip alpha survives at its base. */
    const val EDGE_FALLOFF: Float = 0.29f

    /** Alpha of the top sheen where it enters the glass. */
    const val HIGHLIGHT_ALPHA: Float = 0.10f

    /**
     * The sheen's colour: the matte veil of the approved
     * frosted-glass reference (spike 2, 2026-12-25) —
     * `rgba(226, 244, 236, …)`, a pale Verdigrís white, not a pure
     * white: the veil is what makes the finish read as satin
     * rather than gloss. [HIGHLIGHT_ALPHA] and the bar's
     * [BAR_HIGHLIGHT_ALPHA] are its alphas by seat (reference
     * band 9–14 %).
     */
    val VEIL_COLOR: Color = Color(0xFFE2F4EC)

    /** How far down the surface the top sheen fades out. */
    const val HIGHLIGHT_FRACTION: Float = 0.45f

    /**
     * The floating bar's own light. The similarity pass (SIM-3,
     * 2026-12-19) measured Mountain's bar as uniform — no sheen, an
     * edge ≈ +4 luminance over the body — and the bar asked the kit
     * for that faint light. The approved frosted-glass reference
     * (spike 2, 2026-12-25) supersedes that reading for Aura's bar:
     * its bar carries the recipe's matte veil and light edge like
     * every other floating surface, at the quiet end of the
     * reference's bands (veil 0,09–0,14, edge lip 30–40 %). The bar
     * therefore asks for the veil's floor and an edge just under
     * the recipe's lip; the fallback tint chain (no backdrop)
     * carries the same light, since both live in the shared paint.
     */
    const val BAR_HIGHLIGHT_ALPHA: Float = 0.09f

    /** The bar's edge lip alpha; see [BAR_HIGHLIGHT_ALPHA]. */
    const val BAR_EDGE_ALPHA: Float = 0.30f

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
     * The grain of the backdrop mode, as Haze's noise factor: the
     * fine matte grain of the approved frosted-glass reference
     * (spike 2, 2026-12-25: 3,4–3,8 %), far below the library's own
     * default of 0,15 — the noise is what keeps a blurred flat
     * field from banding, and the reference's satin finish asks
     * for a whisper of it, not a texture.
     */
    const val BACKDROP_NOISE_FACTOR: Float = 0.036f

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
 * How much of what sits behind the glass the tint lets through.
 * The band is the approved frosted-glass reference's (spike 2,
 * 2026-12-25): the tint `#1A1B23` at 35–42 % by seat — [Subtle]
 * the bubble's 35 %, [Standard] the cards' 40 %, [Strong] the IME
 * sheet's 42 %. (The floating bar's nominal 38 % rides [Standard]:
 * two points inside the reference's own tolerance, one strength
 * fewer to keep.) Before the reference, the band sat at
 * 0,74/0,84/0,93 and the glass read as opaque slate; the
 * reference's whole point is that the background shows through.
 * The neighbours still exist so a surface can ask for a quieter
 * or a more private glass without inventing its own alpha (the
 * bubble card picks between the two ends by whether cross-window
 * blur is live; the IME panel takes [Subtle] for its keys and
 * [Strong] is the sheet's seat when a surface asks for it).
 */
enum class GlassStrength(val tintAlpha: Float) {
    Subtle(0.35f),
    Standard(0.40f),
    Strong(0.42f),
}
