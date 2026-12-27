package com.marodriguezd.auratranscribe.ui.bubble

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens

/**
 * The bubble window's painted surface: Material3 `Surface`'s exact
 * painting (shape shadow, optional border, shape-clipped background)
 * WITHOUT Surface's pointer-input node.
 *
 * Why this exists — the 1.3.0 bubble tap failure. Every Material3
 * `Surface` installs an empty pointerInput block over its whole area
 * (a touch blocker, so presses do not leak through an elevated
 * surface to whatever sits behind it in a normal app layout). In this
 * window that node breaks the gesture contract: tap, drag and
 * hold-to-talk live in the service's `PillTouchListener` on the host
 * `ComposeView`, and a view-level listener only receives the events
 * the composition does not claim. `AndroidComposeView` reports an
 * event as handled whenever it was DISPATCHED to any pointer-input
 * node — whether anything consumed it is irrelevant — and a
 * `ViewGroup` whose child handles the DOWN never falls back to its
 * own listener for that gesture. The resting square is one big
 * Surface, so on 1.3.0 every touch on the pill was claimed by the
 * composition and the listener never fired: the bubble rendered,
 * appeared and hid with its scope, but no tap could start a session
 * and no drag could move it. The View-era pill root's children were
 * plain views that never consume touches, so every event fell
 * through to the root listener; this surface restores that
 * fall-through. The only pointer consumers in the bubble window are
 * the controls that mean it: the capsule circles' `clickable` and
 * the card's buttons, switch and rows.
 *
 * Painting parity with `Surface` (material3 1.5.0, checked against
 * its bytecode): a graphicsLayer carrying the shape shadow with
 * clip off, then the border, the background and a shape clip, and
 * `LocalContentColor` provided as `contentColorFor(color)` — the
 * same chain minus the pointer node. Tonal elevation is not
 * applied: every call site passes fully resolved colours and
 * Surface's default tonal elevation is 0 dp, where its overlay is
 * the identity. The shadow's colours ride the same graphicsLayer
 * ([spotColor] / [ambientColor], `Color.Unspecified` = the
 * platform default) — the Ruta B tiles (2026-12-27) are the first
 * callers that tint theirs, per [AuraBubbleTokens].
 *
 * Pinned by `BubbleTouchDispatchContractTest`: no file in this
 * window may compose a Material3 `Surface`, and this file may never
 * grow a pointer-input modifier.
 */
@Composable
fun BubbleSurface(
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 0.dp,
    spotColor: Color = Color.Unspecified,
    ambientColor: Color = Color.Unspecified,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides contentColorFor(color)) {
        val shadowPx = with(LocalDensity.current) { shadowElevation.toPx() }
        Box(
            modifier
                .graphicsLayer {
                    this.shadowElevation = shadowPx
                    this.spotShadowColor = spotColor
                    this.ambientShadowColor = ambientColor
                    this.shape = shape
                    clip = false
                }
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .background(color = color, shape = shape)
                .clip(shape)
        ) {
            content()
        }
    }
}
