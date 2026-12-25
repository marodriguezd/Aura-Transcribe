package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate

/**
 * The aurora canvas of the frosted-glass reference (spike 2,
 * approved 2026-12-25): the layer the glass exists to show. Before
 * it, the app's screens painted the flat `#11131A` background and
 * the glass — even with a real backdrop blur behind it — had
 * nothing to reveal but flat darkness, which is why the shipped
 * glass read as opaque slate. The reference's first move is this
 * canvas: the base with a serene Verdigrís aurora over it —
 * diffuse radial glows of the primary and the mint at the top,
 * centre and bottom of the canvas, a whisper of the amber, and
 * two soft diagonal filaments — so that content and chrome sit on
 * a living field and the frosted surfaces have its colour to
 * soften and pass through.
 *
 * Serene is the discipline: no neon, no animation, alphas low
 * enough that text over the bare canvas never fights it (the
 * glows peak where the reference puts its light, at the canvas
 * edges and behind the floating chrome, not under body text).
 * The light scheme derives its own, quieter aurora (the glows at
 * half strength over its own base), per the house derived-light
 * pattern.
 *
 * Wiring: a shell paints this as the first layer of the content
 * the glass backdrop captures (see [GlassBackdrop]) and the
 * screen's own content above it; in-flow content scrolls over a
 * fixed aurora, as in the reference. The layer is a pure
 * `drawBehind` — no state, no pointer input, nothing measured.
 */
@Composable
fun AuraAuroraBackground(modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val strength = if (LocalAuraDarkTheme.current) 1f else 0.45f
    Box(
        modifier = modifier.drawBehind {
            drawRect(color = base)
            // Top glow: the primary, entering from the upper left
            // — the reference's lit corner, kept below its
            // «green fog» excess by the alpha.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.16f * strength),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.18f, -size.height * 0.06f),
                    radius = size.width * 0.95f,
                ),
            )
            // Centre glow: the mint, right of centre, the field's
            // cool counterweight.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = 0.12f * strength),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.42f),
                    radius = size.width * 0.85f,
                ),
            )
            // Bottom glow: a second breath of the primary under
            // the floating bar's seat, so the bar's frost has the
            // aurora — not only scrolled content — to soften.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.09f * strength),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.28f, size.height * 1.02f),
                    radius = size.width * 0.8f,
                ),
            )
            // The amber whisper: low, right, barely there — the
            // reference's warm accent, never a field of its own.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tertiary.copy(alpha = 0.06f * strength),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.95f, size.height * 0.92f),
                    radius = size.width * 0.55f,
                ),
            )
            // Two diagonal filaments: soft bands of the mint and
            // the primary crossing the field at a shallow angle,
            // fading at both ends — the reference's fine diagonal
            // threads, at an alpha that reads as texture, not
            // stripes.
            filament(
                color = secondary,
                alpha = 0.05f * strength,
                pivot = Offset(size.width * 0.72f, size.height * 0.26f),
                bandHeight = size.height * 0.16f,
            )
            filament(
                color = primary,
                alpha = 0.04f * strength,
                pivot = Offset(size.width * 0.22f, size.height * 0.68f),
                bandHeight = size.height * 0.13f,
            )
        },
    )
}

/**
 * A shell root on the aurora: the aurora layer filling the
 * shell, the caller's content above it. The one-line wiring the
 * activity shells use, so no shell has to compose the layering
 * itself — and so the layering exists exactly once, like the
 * glass recipe it feeds.
 */
@Composable
fun AuraAuroraShell(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        AuraAuroraBackground(Modifier.fillMaxSize())
        content()
    }
}

/** One soft diagonal band, drawn rotated about [pivot]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.filament(
    color: Color,
    alpha: Float,
    pivot: Offset,
    bandHeight: Float,
) {
    rotate(degrees = -16f, pivot = pivot) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    color.copy(alpha = alpha),
                    Color.Transparent,
                ),
                startX = -size.width * 0.2f,
                endX = size.width * 1.2f,
            ),
            topLeft = Offset(-size.width * 0.2f, pivot.y - bandHeight / 2f),
            size = Size(size.width * 1.4f, bandHeight),
        )
    }
}
