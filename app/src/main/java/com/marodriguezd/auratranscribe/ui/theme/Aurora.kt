package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The canvas of the Verdigrís Acústico language (LENGUAJE.md
 * §1.5, §3.1): the scheme's background with the one serene light
 * the design allows it — a single zenithal breath of the primary
 * at the top centre, 4 % on the dark scheme, 3 % on the light,
 * its radius 55 % of the canvas, static. The aurora of the
 * frosted-glass reference (four glows and two diagonal filaments,
 * the field the glass existed to show) is retired with the glass
 * itself: with every surface opaque, a living field under the
 * content would be noise under text, and the language's rule is
 * visual silence — the colour lives in the surfaces, not behind
 * them.
 *
 * Wiring: a shell paints this as its root layer and the screen's
 * own content above it; in-flow content scrolls over the fixed
 * breath, as it scrolled over the aurora. The layer is a pure
 * `drawBehind` — no state, no pointer input, nothing measured.
 */
@Composable
fun AuraAuroraBackground(modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val breathAlpha = if (LocalAuraDarkTheme.current) 0.04f else 0.03f
    Box(
        modifier = modifier.drawBehind {
            drawRect(color = base)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = breathAlpha),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.maxDimension * 0.55f,
                ),
            )
        },
    )
}

/**
 * A shell root on the canvas: the canvas layer filling the
 * shell, the caller's content above it. The one-line wiring the
 * activity shells use, so no shell has to compose the layering
 * itself — and so the layering exists exactly once.
 *
 * The shell also establishes the ambient content colour for
 * everything it hosts: the canvas is a pure `drawBehind` layer,
 * not a `Surface`, so without this provision a bare `Text` or
 * `Icon` under the shell inherits the composition local's
 * default black — on the dark canvas that is black on near-black
 * (reaudit N-01: the About screen's headline, version, section
 * headings and notices body rendered #000000 on #15181D). The
 * provision is the scheme's `onBackground`, the colour the
 * language assigns to text resting on the canvas (§2.7); a
 * screen's own `Surface`/`Scaffold` content colour and every
 * component's own provision still override it locally, exactly
 * as they did the default.
 */
@Composable
fun AuraAuroraShell(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        AuraAuroraBackground(Modifier.fillMaxSize())
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        ) {
            content()
        }
    }
}
