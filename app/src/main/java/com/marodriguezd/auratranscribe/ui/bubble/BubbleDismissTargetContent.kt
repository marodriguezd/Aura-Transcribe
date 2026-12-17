package com.marodriguezd.auratranscribe.ui.bubble

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R

/**
 * The drag-to-dismiss target as a composable — one shape and one hover
 * state, the whole of `overlay_dismiss_target.xml`: a 72 dp frame, a
 * 64 dp scrim circle (4 dp elevation) and the 26 dp close glyph.
 *
 * The hover feedback is the View era's, as state: the circle grows to
 * 1.22 and swaps to the hover scrim (2 dp foreground stroke), the
 * glyph to 1.15 at full alpha from its resting 0.85 — 140 ms, or
 * instantly when animations are unavailable (touch exploration), the
 * same degradation `OverlayDismissTarget.setHover` applied.
 */
@Composable
fun BubbleDismissTargetContent(hover: Boolean) {
    val context = LocalContext.current
    val instant = remember(context) { !waveformAnimationsAllowed(context) }
    val circleScale by animateFloatAsState(
        targetValue = if (hover) 1.22f else 1f,
        animationSpec = if (instant) snap() else tween(140),
        label = "dismissCircleScale",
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
    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(64.dp)
                .graphicsLayer {
                    scaleX = circleScale
                    scaleY = circleScale
                }
                .shadow(4.dp, CircleShape)
                .background(
                    colorResource(
                        if (hover) R.color.overlay_scrim_hover else R.color.overlay_scrim
                    ),
                    CircleShape,
                )
                .border(
                    if (hover) 2.dp else 1.5.dp,
                    colorResource(
                        if (hover) R.color.overlay_scrim_fg else R.color.overlay_scrim_stroke
                    ),
                    CircleShape,
                )
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = null,
                tint = colorResource(R.color.overlay_scrim_fg),
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        alpha = iconAlpha
                    },
            )
        }
    }
}
