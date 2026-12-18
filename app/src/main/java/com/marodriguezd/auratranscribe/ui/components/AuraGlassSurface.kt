package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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

/**
 * The one tinted-glass surface of the visual phase (DV-2, «Receta
 * 2 · Cristal tintado»): the component every glass surface in the
 * app is built from — activity cards, the bubble pill and card,
 * the IME bar and panel, the subtitle strip — so the recipe exists
 * exactly once. Tokens live in [AuraGlass]; the decided recipe is
 * the slate-green tint dominant at [GlassStrength.Standard]
 * opacity, a 1 dp edge hairline, a soft sheen from the top, and
 * squircle corners.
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
 * **Blur is not painted here.** Whether what sits behind the glass
 * is blurred is a *window* property, decided by
 * `GlassBlurPolicy` per window kind and applied by the host
 * through `GlassWindowBlur` (overlay windows only — see the
 * policy's doc for the measured per-kind verdict). This
 * composable paints the identical tint in both mechanisms, which
 * is what makes the policy's fallback invisible: with blur, the
 * translucent fraction shows a softened background; without, the
 * same fraction over the app's own slate background composites to
 * the same board glass.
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
    tint: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val edge = BorderStroke(
        width = AuraGlass.EdgeWidth,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AuraGlass.EDGE_ALPHA),
    )
    CompositionLocalProvider(LocalContentColor provides contentColorFor(tint)) {
        val shadowPx = with(LocalDensity.current) { shadowElevation.toPx() }
        Box(
            modifier
                .graphicsLayer {
                    this.shadowElevation = shadowPx
                    this.shape = shape
                    clip = false
                }
                .border(edge, shape)
                .background(color = tint.copy(alpha = strength.tintAlpha), shape = shape)
                .clip(shape)
        ) {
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
                            0f to Color.White.copy(alpha = AuraGlass.HIGHLIGHT_ALPHA),
                            AuraGlass.HIGHLIGHT_FRACTION to Color.Transparent,
                        ),
                        shape = shape,
                    )
            )
            content()
        }
    }
}
