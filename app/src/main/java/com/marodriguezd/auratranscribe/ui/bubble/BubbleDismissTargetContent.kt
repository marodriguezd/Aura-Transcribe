package com.marodriguezd.auratranscribe.ui.bubble

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleRecordDiscard

/**
 * The drag-to-dismiss target as a composable — one shape and one
 * hover state, the whole of `overlay_dismiss_target.xml`'s
 * successor: a 72 dp squircle (the discard seat of §2.3 — 22 dp
 * equiv., n = 3.5) in the bubble family's contained coral
 * register: [AuraBubbleTokens.DismissSurface] fill, the
 * error-ink hairline at 38 % -> 12 %, the 24 dp close glyph in
 * [AuraBubbleTokens.DismissGlyph], under the family's tinted
 * dual shadow at 12 dp. The body is centred in a 96 dp frame:
 * the 12 dp of margin around it is the shadow's, so the target
 * the design fixes at 72 dp paints its full shadow inside its
 * window (the window grew by the margin and its offset fell by
 * the same 12 dp — the target's centre on screen does not move;
 * see `OverlayDismissTarget`). The circle and the legacy scrim
 * paint it wore until wave 4 (the `overlay_scrim` resources,
 * retired from `colors.xml` with this seat) are gone.
 *
 * The hover feedback is the View era's, as state, re-painted:
 * the body grows to 1.22 and the glyph to 1.15 at full alpha
 * from its resting 0.85 — 140 ms, or instantly when animations
 * are unavailable (touch exploration), the same degradation
 * `OverlayDismissTarget.setHover` applied. The design fixes no
 * hover variant of its own; the growth is the feedback, and it
 * rides the new paint unchanged.
 */
@Composable
fun BubbleDismissTargetContent(hover: Boolean) {
    val context = LocalContext.current
    val instant = remember(context) { !waveformAnimationsAllowed(context) }
    val bodyScale by animateFloatAsState(
        targetValue = if (hover) 1.22f else 1f,
        animationSpec = if (instant) snap() else tween(140),
        label = "dismissBodyScale",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (hover) 1.15f else 1f,
        animationSpec = if (instant) snap() else tween(140),
        label = "dismissIconScale",
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (hover) 1f else 0.85f,
        animationSpec = if (instant) snap() else tween(140),
        label = "dismissIconAlpha",
    )
    val description = stringResource(R.string.floating_dismiss_description)
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(72.dp)
                .graphicsLayer {
                    scaleX = bodyScale
                    scaleY = bodyScale
                },
        ) {
            BubbleSurface(
                shape = AuraSquircleRecordDiscard,
                color = AuraBubbleTokens.DismissSurface,
                shadowElevation = AuraBubbleTokens.Elevation,
                spotColor = AuraBubbleTokens.SpotShadowColor,
                ambientColor = AuraBubbleTokens.AmbientShadowColor,
                border = BorderStroke(
                    AuraBubbleTokens.BorderWidth,
                    Brush.verticalGradient(AuraBubbleTokens.BorderDismiss),
                ),
                modifier = Modifier.semantics { contentDescription = description },
            ) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        tint = AuraBubbleTokens.DismissGlyph,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                                alpha = iconAlpha
                            },
                    )
                }
            }
        }
    }
}
