package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The floating bubble's own paint tokens since the maintainer's
 * Ruta B verdict (2026-12-27): the «cámara acústica concéntrica»
 * (concentric acoustic chamber) that the Neon proposal specified
 * and the maintainer chose over the opaque-monolith route.
 *
 * The family is the whole material of the overlay window, and
 * since wave 4 of the Verdigrís Acústico language it is the
 * window's only material: the pill's chamber (an opaque matte
 * bezel framing the sunken well reserved to the surfaces where
 * Aura *listens* — the resting square and the active capsule's
 * centre — with the action tiles as single-plane solids of the
 * same family), the expanded card (this bezel as its body, the
 * well as its header band, the deep affirmative as its one
 * action) and the drag-to-dismiss target (the contained coral
 * register below). The window itself is opaque and carries no
 * blur: the surface alpha the retired blur verdict used to push
 * into the card's state has no consumer left, and neither has
 * the scrim paint the target wore before this wave.
 *
 * Every value here is a literal, invariant across the light and
 * dark schemes: an overlay does not know the luminance of the
 * app beneath it, so the family is anchored to the dark
 * Verdigrís register on both themes, exactly as the proposal's
 * §1 argues.
 *
 * Values are the proposal's Ruta B table, verbatim where Compose
 * can carry them — since the fidelity piece (audit D-34) that
 * includes the per-piece Lamé exponents the seats pass to their
 * shapes and the centre wave's fixed geometry below. The one
 * transfer that remains, the brand mark's own bar drawing
 * against the proposal's redrawing of it, is recorded in
 * `BubblePill`'s doc, where the paint lives.
 */
object AuraBubbleTokens {

    // ── Shadow (shared with the proposal's Ruta A) ───────────
    /** Bubble and tile elevation: 12 dp, tinted — the soft dual
     * shadow that separates the piece on light backgrounds where
     * the old 6 dp default-black shadow all but vanished. */
    val Elevation: Dp = 12.dp
    val SpotShadowColor: Color = Color(0x570B0E14)
    val AmbientShadowColor: Color = Color(0x2E0B0E14)

    // ── Brand and glyph colours ──────────────────────────────
    val BrandPrimary: Color = Color(0xFFA5D48B)
    val BrandSecondary: Color = Color(0xFF85D7AE)
    val ConfirmGlyph: Color = Color(0xFFC4EEB2)
    val ConfirmGlyphBusy: Color = Color(0xFF6D8779)
    val CancelGlyph: Color = Color(0xFFA8B8B2)
    val ErrorDot: Color = Color(0xFFF2746B)
    val PasteBadgeSurface: Color = Color(0xFF274B39)

    /** The centre visor's non-wave glyphs (paste / mark): the
     * proposal specifies no colour for them, so they take the
     * proposal's own light neutral (its card title colour) on
     * the dark well, in place of the scheme's `onSurface`, which
     * a light scheme would resolve dark against the well. */
    val CentreGlyph: Color = Color(0xFFEDF4EE)

    // ── Ruta B surfaces ──────────────────────────────────────
    /** The opaque matte bezel of the listening zones, and the
     * resting square's outer body. */
    val BezelBase: Color = Color(0xFF242E33)

    /** The sunken well: the darkest plane of the family, which
     * is what raises the mark's contrast on any background. */
    val WellSurface: Color = Color(0xFF13191D)

    /** The well while a delivery confirmation shows (1 100 ms):
     * the same chamber, greened. */
    val WellConfirmSurface: Color = Color(0xFF162E22)

    /** The well's micro-ambience: the primary at 9 % in the
     * centre, gone by 72 % of the well's short-side radius —
     * strictly confined to the well. */
    val WellGlowCenter: Color = Color(0x17A5D48B)

    /** Cancel and copy tiles: one flat plane, the family's
     * neutral step. */
    val SurfaceCancel: Color = Color(0xFF273136)
    val SurfaceCopy: Color = Color(0xFF273136)

    /** The confirm tile: the family's deep green — a deeper tone
     * of the same family, never the saturated scheme primary the
     * old tile wore (the tonal break the maintainer measured). */
    val SurfaceConfirm: Color = Color(0xFF224434)
    val SurfaceConfirmBusy: Color = Color(0xFF1E2D27)

    /** The dismiss target's fill: the contained coral register —
     * the dark scheme's errorContainer, invariant like the rest
     * of the family (§3.21 names this pair the scrim's opaque
     * successor for the discard seat). */
    val DismissSurface: Color = Color(0xFF2E1E22)

    /** The dismiss glyph, and the card record row's glyph while
     * recording: the dark scheme's onErrorContainer. */
    val DismissGlyph: Color = Color(0xFFF4948C)

    // ── Borders (1 dp vertical gradients, top → mid → bottom) ─
    /** The family's one border width: the outer hairline, the
     * carved bevel ring and every tile border are all 1 dp. */
    val BorderWidth: Dp = 1.dp

    /** The bezel's outer hairline. */
    val BorderOuter: List<Color> =
        listOf(Color(0x42D8EFE2), Color(0x1F85D7AE), Color(0x12E2F4EC))

    /** The well's carved bevel: shadow at the top, the Verdigrís
     * reflection at the base, transparent between. */
    val BorderWellBevel: List<Color> =
        listOf(Color(0xA605080B), Color(0x0013191D), Color(0x2EA5D48B))

    val BorderCancel: List<Color> = listOf(Color(0x2BD4EDE0), Color(0x0DD4EDE0))
    val BorderConfirm: List<Color> = listOf(Color(0x5CA5D48B), Color(0x2485D7AE))
    val BorderConfirmBusy: List<Color> = listOf(Color(0x24A5D48B), Color(0x0D85D7AE))
    val BorderCopy: List<Color> = listOf(Color(0x4285D7AE), Color(0x1485D7AE))

    /** The dismiss target's hairline: the error ink (#F2746B)
     * at 38 % -> 12 %, the Ruta B table's gradient. */
    val BorderDismiss: List<Color> = listOf(Color(0x61F2746B), Color(0x1FF2746B))

    // ── Chamber geometry ─────────────────────────────────────
    /** The well's uniform inset from the bezel's edge. */
    val WellInset: Dp = 4.5.dp

    /** The carved bevel ring sits on the outline inset by this
     * much, so its 1 dp stroke spans the well's own edge. */
    val WellBevelInset: Dp = 5.0.dp

    /** The active centre capsule's fixed width (the proposal's
     * geometry table): the visor inside it is 115 × 39 dp. */
    val CentreWidth: Dp = 124.dp

    /** The well corner radius on the resting square: half the
     * 47 dp well, the true-squircle limit case. */
    val RestingWellRadius: Dp = 23.5.dp

    /** The well corner radius on the centre capsule: half the
     * 39 dp visor height. */
    val CentreWellRadius: Dp = 19.5.dp

    // ── Centre wave geometry (Ruta B §4.2) ───────────────────
    /** The centre visor's wave, as the seed fixes it: 11 bars
     * of 3,0 dp with 4,0 dp gaps — a 73 dp row centred in the
     * 115 dp visor — and bar heights ranging 7–24 dp. Only the
     * geometry is fixed here; the shaping math is
     * [com.marodriguezd.auratranscribe.WaveformEnvelope]'s,
     * whose targets and weights are count-parameterised, so
     * the live wave the level drives is the same one, drawn at
     * the proposal's bar geometry. */
    val WaveBarCount: Int = 11
    val WaveBarWidth: Dp = 3.dp
    val WaveBarGap: Dp = 4.dp
    val WaveWidth: Dp = 73.dp
    val WaveHeight: Dp = 24.dp
    val WaveMinBarHeight: Dp = 7.dp
    val WaveMaxBarHeight: Dp = 24.dp
}
