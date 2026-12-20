package com.marodriguezd.auratranscribe.ui.bubble

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * The bubble window's composition root: the service's theme around the
 * one surface the window currently wears — the pill or the card.
 *
 * The surface switch replays the View era's enter animations
 * (`animatePanelIn` / `animatePillIn`): the incoming surface fades in
 * (card 200 ms with a 10 dp rise, pill 160 ms), the outgoing one is
 * simply gone, exactly as the two roots traded visibility before. The
 * first composition never animates: at service start the pill's
 * appearance belongs to the scope controller's window fade, as it did
 * when `setupOverlayView` made the window visible.
 *
 * The theme is state, not context (spike risks R2/R4): [BubbleComposeHost.darkTheme]
 * follows the ThemePrefs marker the service pushes, and
 * [BubbleComposeHost.windowVisible] gates the waveform's frame loop
 * while the scope has the window GONE.
 */
@Composable
fun BubbleOverlayRoot(
    host: BubbleComposeHost,
    onPillCancel: () -> Unit,
    onPillConfirm: () -> Unit,
    onPillCopy: () -> Unit,
    cardCallbacks: BubbleCardCallbacks,
) {
    val darkTheme by host.darkTheme.collectAsState()
    AuraTheme(darkTheme = darkTheme) {
        val panelOpen by host.panelOpen.collectAsState()
        val windowVisible by host.windowVisible.collectAsState()
        val level by host.audioLevel.collectAsState()
        val context = LocalContext.current
        val density = LocalDensity.current
        var composed by remember { mutableStateOf(false) }
        val enter = remember { Animatable(1f) }
        LaunchedEffect(panelOpen) {
            if (!composed) {
                composed = true
                return@LaunchedEffect
            }
            if (!waveformAnimationsAllowed(context)) {
                enter.snapTo(1f)
                return@LaunchedEffect
            }
            enter.snapTo(0f)
            enter.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (panelOpen) 200 else 160,
                    easing = LinearOutSlowInEasing,
                ),
            )
        }
        val enterModifier = Modifier.graphicsLayer {
            alpha = enter.value
            translationY = if (panelOpen) (1f - enter.value) * with(density) { 10.dp.toPx() } else 0f
        }
        if (panelOpen) {
            val cardState by host.cardState.collectAsState()
            BubbleCard(
                state = cardState,
                level = level,
                waveformActive = windowVisible,
                callbacks = cardCallbacks,
                modifier = enterModifier,
            )
        } else {
            val pillState by host.pillState.collectAsState()
            BubblePill(
                state = pillState,
                level = level,
                onCancel = onPillCancel,
                onConfirm = onPillConfirm,
                onCopy = onPillCopy,
                waveformActive = windowVisible,
                modifier = enterModifier,
            )
        }
    }
}
