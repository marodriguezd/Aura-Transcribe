package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The surface tiers of the Verdigrís Acústico language
 * (LENGUAJE.md §2.2): every surface of the app belongs to exactly
 * one. Canvas (N0) is not a tier here — it is the shell's own
 * paint (see [AuraAuroraShell]); the acoustic chamber (CA) is
 * [AuraAcousticChamber].
 */
enum class AuraSurfaceTier {
    /** N1: in-flow groups, sections and flat list cards. */
    MonolithFlow,

    /** N2: content cards — history, models, style, quick cards,
     * the hero container. */
    MonolithElevated,

    /** N3: what floats — the bottom bar, dialogs, the bubble
     * card, the IME sheet, the subtitle strip. */
    MonolithFloating,
}

/**
 * The one opaque surface of the language (§2.8, kit item 1): the
 * replacement for the retired glass surface, in the whole
 * Compose half. Where the glass tinted at 0.35–0.42 alpha over
 * a veil, a sheen and — in the bar — a captured, blurred
 * background, [AuraSurface] paints the tier's monolith at
 * alpha 1.0, always:
 * the opaque fill and the 1 dp hairline of §2.2, the tier's dual
 * shadow, and nothing else. There is no blur and no translucency
 * left to configure.
 *
 * The fills and hairlines resolve from [AuraDesignTokens.Monolith]
 * by tier and scheme — NOT from the scheme's container roles,
 * which §2.1 sets differently in the light scheme (see the
 * tokens' doc). A caller whose seat §3 assigns a role fill (the
 * amber setup card on `tertiaryContainer`, the dictionary
 * candidate on `primaryContainer`) passes [containerColor]; the
 * hairline and shadow stay the tier's. The one seat §3 gives a
 * hairline of its own — the amber setup/pipeline card, whose
 * 1 dp ring is the amber gradient of §2.2 — passes [borderBrush]
 * to override the tier's ring with it.
 *
 * **Painting is `BubbleSurface`'s chain**, as the glass's was: a
 * shadow with clip off, then the border, the background and a
 * shape clip, with `LocalContentColor` provided as
 * `contentColorFor(fill)`. There is deliberately **no Material3
 * `Surface` and no pointer-input node anywhere in this chain**:
 * in the overlay and IME windows the gestures live in view-level
 * listeners on the host view, and a composition that claims
 * touches starves them — the 1.3.0 bubble tap failure, pinned by
 * `BubbleTouchDispatchContractTest`. Clickable content inside
 * remains the caller's deliberate choice, as in the bubble.
 *
 * The overlay invariant of §2.2 (MonolithFloating paints #242E33
 * inside overlay windows, whatever the scheme) is not applied
 * here: the tier resolves by the pushed scheme, as the glass
 * resolved its tint, and the seats that float over other apps
 * take the invariant when their own waves re-seat them (the
 * bubble card in wave 4, the IME sheet and the caption strip in
 * wave 5).
 */
@Composable
fun AuraSurface(
    modifier: Modifier = Modifier,
    shape: Shape = AuraSquircleLarge,
    tier: AuraSurfaceTier = AuraSurfaceTier.MonolithElevated,
    containerColor: Color = Color.Unspecified,
    borderBrush: Brush? = null,
    shadowElevation: Dp? = null,
    content: @Composable () -> Unit,
) {
    val dark = LocalAuraDarkTheme.current
    val monolith = AuraDesignTokens.Monolith
    val fill = if (containerColor != Color.Unspecified) {
        containerColor
    } else {
        when (tier) {
            AuraSurfaceTier.MonolithFlow ->
                if (dark) monolith.FlowFillDark else monolith.FlowFillLight
            AuraSurfaceTier.MonolithElevated ->
                if (dark) monolith.ElevatedFillDark else monolith.ElevatedFillLight
            AuraSurfaceTier.MonolithFloating ->
                if (dark) monolith.FloatingFillDark else monolith.FloatingFillLight
        }
    }
    val borderStops = when (tier) {
        AuraSurfaceTier.MonolithFlow ->
            if (dark) monolith.FlowBorderDark else monolith.FlowBorderLight
        AuraSurfaceTier.MonolithElevated ->
            if (dark) monolith.ElevatedBorderDark else monolith.ElevatedBorderLight
        AuraSurfaceTier.MonolithFloating ->
            if (dark) monolith.FloatingBorderDark else monolith.FloatingBorderLight
    }
    val tierBorderBrush = if (borderStops.size == 1) {
        SolidColor(borderStops[0])
    } else {
        Brush.verticalGradient(borderStops)
    }
    val resolvedBorderBrush = borderBrush ?: tierBorderBrush
    val elevation = shadowElevation ?: when (tier) {
        AuraSurfaceTier.MonolithFlow -> 0.dp
        AuraSurfaceTier.MonolithElevated ->
            if (dark) 0.dp else AuraDesignTokens.Elevation.ElevatedCardLight
        AuraSurfaceTier.MonolithFloating -> AuraDesignTokens.Elevation.FloatingBar
    }
    val spot: Color
    val ambient: Color
    when (tier) {
        AuraSurfaceTier.MonolithElevated -> {
            spot = monolith.ElevatedSpotLight
            ambient = monolith.ElevatedAmbientLight
        }
        else -> {
            spot = if (dark) {
                AuraDesignTokens.Elevation.SpotDark
            } else {
                AuraDesignTokens.Elevation.SpotLight
            }
            ambient = if (dark) {
                AuraDesignTokens.Elevation.AmbientDark
            } else {
                AuraDesignTokens.Elevation.AmbientLight
            }
        }
    }
    CompositionLocalProvider(LocalContentColor provides contentColorFor(fill)) {
        Box(
            modifier
                .shadow(
                    elevation = elevation,
                    shape = shape,
                    clip = false,
                    ambientColor = ambient,
                    spotColor = spot,
                )
                .background(color = fill, shape = shape)
                .border(BorderStroke(1.dp, resolvedBorderBrush), shape)
                .clip(shape)
        ) {
            content()
        }
    }
}
