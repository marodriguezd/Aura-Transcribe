package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraGlass
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleLarge
import com.marodriguezd.auratranscribe.ui.theme.GlassStrength
import com.marodriguezd.auratranscribe.ui.theme.LocalGlassBackdrop
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

/**
 * The one tinted-glass surface of the visual phase (DV-2, «Receta
 * 2 · Cristal tintado»): the component every glass surface in the
 * app is built from — activity cards, the bubble pill and card,
 * the IME bar and panel, the subtitle strip — so the recipe exists
 * exactly once. Tokens live in [AuraGlass]; the decided recipe is
 * the slate-green tint dominant at [GlassStrength.Standard]
 * opacity, a 1 dp edge hairline, a soft sheen from the top, and
 * squircle corners. (The quantities are the frosted-glass
 * reference's since spike 2, 2026-12-25 — see [AuraGlass]: the
 * tint band, the gradient edge and the matte veil supersede the
 * board's numbers; the chain below is unchanged.)
 *
 * **Painting is `BubbleSurface`'s chain** (the bubble window's
 * surface from the 1.3.1 hotfix), extended with the tint alpha and
 * the sheen: a graphicsLayer carrying the shape shadow with clip
 * off, then the border, the tinted background and a shape clip,
 * with `LocalContentColor` provided as `contentColorFor(tint)`.
 * There is deliberately **no Material3 `Surface` and no
 * pointer-input node anywhere in this chain**: in the overlay and
 * IME windows the gestures live in view-level listeners on the
 * host view, and a composition that claims touches starves them —
 * the 1.3.0 bubble tap failure, pinned by
 * `BubbleTouchDispatchContractTest` and re-pinned for this file by
 * `VisualFoundationContractTest`. Clickable content inside the
 * glass remains the caller's deliberate choice, as in the bubble.
 *
 * **Window blur is not painted here.** Whether what sits behind
 * the glass is blurred *across windows* is a *window* property,
 * decided by `GlassBlurPolicy` per window kind and applied by the
 * host through `GlassWindowBlur` (overlay windows only — see the
 * policy's doc for the measured per-kind verdict). This
 * composable paints the identical tint in both mechanisms, which
 * is what makes the policy's fallback invisible: with blur, the
 * translucent fraction shows a softened background; without, the
 * same fraction over the app's own slate background composites to
 * the same board glass.
 *
 * **The flat register is painted here too** (the similarity
 * pass, 2026-12-19, deciding the polish audit's parked I4): the
 * same component in its `flat` mode is Mountain's *in-flow*
 * language. Measured on Mountain's device captures, its in-flow
 * cards are flat — the tint token as an opaque tonal step, no
 * resolvable border, no sheen — separated from the background
 * and from each other by tone alone, because over a flat
 * background glass furniture buys nothing. So the finish splits
 * by seat, not by screen: surfaces that *float* (the bottom bar,
 * dialogs, panels, the window surfaces) keep the glass above —
 * hairline, sheen and the backdrop/window blur behind them —
 * and surfaces that sit *in flow* (cards, groups, the status
 * line) paint the flat register: the same tint at full opacity,
 * the same squircle, no edge and no sheen. The tint token is
 * shared, so a card and the bar still read as one material at
 * two depths. Flat never combines with the backdrop mode: an
 * in-flow surface is the backdrop's *source*, not a consumer.
 *
 * **The backdrop mode is painted here** (polish pass P1, the
 * polish audit's §1.4): the in-window half of the material. A
 * surface that opts in with `backdrop = true` paints, *under* the
 * unchanged recipe, the window content a root marked as the
 * capture source (`LocalGlassBackdrop`, see `GlassBackdrop`),
 * blurred by Haze at the house radius with the house grain — so
 * chrome floating over scrolling content frosts for real, the
 * way Mountain's bar does. The tint chain above it is untouched:
 * the recipe rides over the blur exactly as it rides over the
 * window blur, which is the house model of glass. The mode is
 * active only when `AuraGlass.backdropRenders` says so (a source
 * was provided and the platform renders the capture, SDK ≥ 31);
 * in every other case the chain below is the pre-P1 chain
 * verbatim, so a surface that opts in degrades to today's glass,
 * never to a fake. The opt-in defaults off: in-flow surfaces are
 * sources, not consumers (over the flat background a backdrop
 * blur is a visual no-op with a real cost), and only surfaces
 * that genuinely float over content ask for it.
 *
 * **The edge and the sheen are per-surface light, defaulting to
 * the recipe.** A surface whose reference measures a different
 * light passes [edgeAlpha] / [sheenAlpha] (the floating bar is
 * the one consumer: Mountain's bar body is uniform with a barely
 * present edge — `AuraGlass.BAR_HIGHLIGHT_ALPHA` /
 * `AuraGlass.BAR_EDGE_ALPHA`, similarity pass SIM-3). The two
 * alphas ride the shared chain, so the backdrop mode and the
 * tint-only fallback carry the same light.
 *
 * The tint resolves from the colour scheme
 * (`surfaceContainerLow` is #1A1B23 on the dark scheme, exactly
 * the board tint; the light scheme derives its own per DV-5), so
 * the component needs a `MaterialTheme` — all three window kinds
 * provide one (the activity directly, the overlay and IME hosts
 * through their pushed-theme `AuraTheme`, as the bubble root does
 * today).
 */
@Composable
fun AuraGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = AuraSquircleLarge,
    strength: GlassStrength = GlassStrength.Standard,
    backdrop: Boolean = false,
    blurRadius: Dp = AuraGlass.BLUR_BEHIND_RADIUS_DP.dp,
    flat: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shadowElevation: Dp = 0.dp,
    edgeAlpha: Float = AuraGlass.EDGE_ALPHA,
    sheenAlpha: Float = AuraGlass.HIGHLIGHT_ALPHA,
    content: @Composable () -> Unit,
) {
    val edgeBase = MaterialTheme.colorScheme.onSurface
    val edge = BorderStroke(
        width = AuraGlass.EdgeWidth,
        // The edge is a gradient of light, not a hairline of one
        // alpha (frosted-glass reference, spike 2, 2026-12-25):
        // the lip carries the caller's alpha and it falls by
        // EDGE_FALLOFF towards the base, so the surface reads as
        // lit from above at every size.
        brush = Brush.verticalGradient(
            colors = listOf(
                edgeBase.copy(alpha = edgeAlpha),
                edgeBase.copy(alpha = edgeAlpha * AuraGlass.EDGE_FALLOFF),
            ),
        ),
    )
    CompositionLocalProvider(LocalContentColor provides contentColorFor(tint)) {
        // The flat register never consumes the backdrop: in-flow
        // content is what the capture records, not what reads it.
        val backdropState = if (backdrop && !flat) LocalGlassBackdrop.current else null
        val backdropActive = AuraGlass.backdropRenders(
            sourcePresent = backdropState != null,
            sdkInt = Build.VERSION.SDK_INT,
        )
        // The house blur as a Haze style: the surface's own radius
        // (the reference's per-seat 24/26/28 dp) and the recipe's
        // grain, no tint of its own — the tint chain below paints
        // it, unchanged. Styles compare by identity in Haze, so
        // the style is remembered once per surface and radius.
        val backdropStyle = remember(blurRadius) {
            HazeBlurStyle {
                blurRadius(blurRadius)
                noiseFactor(AuraGlass.BACKDROP_NOISE_FACTOR)
            }
        }
        val shadowPx = with(LocalDensity.current) { shadowElevation.toPx() }
        var paint = modifier
            .graphicsLayer {
                this.shadowElevation = shadowPx
                this.shape = shape
                clip = false
            }
        if (backdropActive && backdropState != null) {
            // The blur is a rectangular draw effect; the leading
            // clip binds it to the squircle before it paints, and
            // then covers the border, tint and content too — the
            // trailing clip below is the same clip in the other
            // position, so the two modes differ only by the blur
            // layer itself. No pointer-input node is added in
            // either mode: the touch contract above holds.
            paint = paint
                .clip(shape)
                .hazeBlur(
                    input = HazeInput.Sources(backdropState),
                    style = backdropStyle,
                )
        }
        if (flat) {
            // The flat register: the tint as an opaque tonal
            // step, clipped to the shape — no hairline and no
            // sheen over it, so the card separates from the
            // background by tone alone, as Mountain's in-flow
            // cards do. The layer and the content colour above
            // are the glass chain's own, so the two registers
            // differ only in this finish.
            paint = paint
                .background(color = tint, shape = shape)
                .clip(shape)
        } else {
            paint = paint
                .border(edge, shape)
                .background(color = tint.copy(alpha = strength.tintAlpha), shape = shape)
            if (!backdropActive) {
                paint = paint.clip(shape)
            }
        }
        Box(paint) {
            if (!flat) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            // Fractional stops: with the default
                            // infinite end the offsets are fractions of
                            // the surface's own height, so the sheen
                            // always fades by HIGHLIGHT_FRACTION of the
                            // glass, whatever its size.
                            brush = Brush.verticalGradient(
                                0f to AuraGlass.VEIL_COLOR.copy(alpha = sheenAlpha),
                                AuraGlass.HIGHLIGHT_FRACTION to Color.Transparent,
                            ),
                            shape = shape,
                        )
                )
            }
            content()
        }
    }
}
