package com.marodriguezd.auratranscribe.ui.ime

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import kotlinx.coroutines.withTimeoutOrNull

// The repeat cadence of the View-era `installRepeatKey`
// (REPEAT_INITIAL_DELAY / REPEAT_INTERVAL), owned here now that the
// repeat itself lives in the repeat key's press handling.
private const val REPEAT_INITIAL_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 50L

/**
 * The IME's input view as composables — `ime_layout.xml`'s sections,
 * one to one:
 *
 * - status row: status text, the "AI Fix" switch, the cancel action
 *   (the layout's ProgressBar was never shown by the service —
 *   `updateUiState()` set it GONE unconditionally — so it is not
 *   rendered; that is parity, not an omission, and the dead chrome
 *   retired with the layout)
 * - the dictation card with the live partial (`bg_dictation_card`)
 * - the record surface: level halo, record circle, hint
 * - the key row: switch keyboard / space / enter / backspace on
 *   `bg_ime_key` surfaces
 *
 * Geometry and colours come from the layout and its drawables:
 * 12 dp root padding on `colorSurface`, keys 48 dp tall
 * (`min_touch_target`) with 12 dp corners
 * (`m3_shape_corner_medium`) on `colorSurfaceContainerHighest`, the
 * card at 28 dp radius on `colorSurfaceContainerHigh` with a 1 dp
 * `colorOutlineVariant` hairline, the record circle 84 dp on
 * `colorPrimaryContainer` (error while recording). Under `AuraTheme`
 * those roles are the Verdigrís scheme (P3.5), as the concept image
 * (`ia-ime.webp`) shows: dark surface, green halo and record disc,
 * tonal keys.
 */
/**
 * The input view's root composable — what the service hands to
 * `ImeComposeHost.setContent`. It collects the host's flows (the
 * overlay root, `BubbleOverlayRoot`, does the same job for the
 * bubble) and dresses the keyboard in `AuraTheme`, whose dark side
 * follows the ThemePrefs marker the service pushes into
 * [ImeComposeHost.darkTheme] at input-view creation — the Compose
 * spelling of the night-wrapped inflation context the View era used.
 */
@Composable
fun ImeInputView(host: ImeComposeHost, callbacks: ImeCallbacks) {
    val state by host.uiState.collectAsState()
    val level by host.audioLevel.collectAsState()
    val visible by host.windowVisible.collectAsState()
    val darkTheme by host.darkTheme.collectAsState()
    AuraTheme(darkTheme = darkTheme) {
        ImeKeyboard(
            state = state,
            audioLevel = level,
            windowVisible = visible,
            callbacks = callbacks,
        )
    }
}

@Composable
fun ImeKeyboard(
    state: ImeUiState,
    audioLevel: Float,
    windowVisible: Boolean,
    callbacks: ImeCallbacks,
    modifier: Modifier = Modifier,
) {
    // The View era pads the root's bottom with the system-bars +
    // display-cutout bottom inset (the OnApplyWindowInsetsListener in
    // buildInputView), on top of the layout's 12 dp. Same reading,
    // Compose spelling: the union of both types' bottoms (the largest
    // per side, as View's getInsets reports for a type mask).
    val density = LocalDensity.current
    val bottomBars = maxOf(
        WindowInsets.systemBars.getBottom(density),
        WindowInsets.displayCutout.getBottom(density),
    )
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .padding(
                start = 12.dp,
                top = 12.dp,
                end = 12.dp,
                bottom = 12.dp + with(density) { bottomBars.toDp() },
            ),
    ) {
        ImeStatusRow(state, callbacks)
        if (state.partialText.isNotEmpty()) {
            ImePartialCard(state.partialText)
        }
        ImeRecordSurface(state, audioLevel, windowVisible, callbacks)
        ImeKeyRow(callbacks)
    }
}

@Composable
private fun ImeStatusRow(state: ImeUiState, callbacks: ImeCallbacks) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = state.statusText,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // The layout's MaterialSwitch carries its label as the switch's
        // own text; the Material3 Switch has no text slot, so the label
        // rides beside it — same string, same styles.
        Text(
            text = stringResource(R.string.ime_ai_fix_toggle),
            modifier = Modifier.padding(end = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
        Switch(
            checked = state.ppChecked,
            onCheckedChange = callbacks.onPpToggle,
            enabled = state.ppEnabled,
            modifier = Modifier.padding(end = 8.dp),
        )
        if (state.cancelVisible) {
            TextButton(onClick = callbacks.onCancel) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ImePartialCard(partialText: String) {
    val shape = RoundedCornerShape(28.dp)
    val scrollState = rememberScrollState()
    // fullScroll(FOCUS_DOWN) after every partial: stay pinned to the
    // newest words, as the ScrollView does today.
    LaunchedEffect(partialText) {
        scrollState.scrollTo(scrollState.maxValue)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(bottom = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(8.dp),
    ) {
        Text(
            text = partialText,
            modifier = Modifier
                .verticalScroll(scrollState)
                .padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun ImeRecordSurface(
    state: ImeUiState,
    audioLevel: Float,
    windowVisible: Boolean,
    callbacks: ImeCallbacks,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            // recordContainer.setEnabled + setAlpha(0.5): the whole
            // surface dims and stops answering while the engine is busy.
            .alpha(if (state.recordEnabled) 1f else 0.5f)
            // The View-era tap target was the whole 132 dp container
            // (recordContainer's own click listener), not just the
            // circle: the surface keeps that target, with the hint as
            // its TalkBack description, as the spike's circle had it.
            // No press indication: the container had no background,
            // so a tap showed nothing — unlike the keys, whose
            // bg_ime_key ripple the plain clickable keeps by default.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = state.recordEnabled,
                role = Role.Button,
            ) { callbacks.onRecordTap() }
            .semantics { contentDescription = state.hintText },
        contentAlignment = Alignment.Center,
    ) {
        ImeMicHalo(level = audioLevel, active = windowVisible && state.recording)
        val circleColor =
            if (state.recording) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primaryContainer
        val iconColor =
            if (state.recording) MaterialTheme.colorScheme.onError
            else MaterialTheme.colorScheme.onPrimaryContainer
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(circleColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(
                    if (state.headsetIcon) R.drawable.ic_headset else R.drawable.ic_mic,
                ),
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = iconColor,
            )
        }
        Text(
            text = state.hintText,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                // accessibilityLiveRegion="polite" on ime_hint.
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/**
 * `MicLevelView` ported to a Canvas: two concentric discs around the
 * record circle, radii and alphas exactly the view's —
 * `r = min/2 · (0.42 + 0.28 · level)`, inner alpha `45 + 90 · level`,
 * outer disc at `1.25 r` with alpha `16 + 40 · level`, in the theme's
 * primary. The view eases toward the target over 60 ms with a
 * ValueAnimator; `animateFloatAsState(tween(60))` is the same ease.
 * When the window is hidden or no session is live the level is drawn
 * as-is with no animation in flight — a hidden IME window must not
 * keep a frame loop alive (host risk: hide does not detach).
 */
@Composable
private fun ImeMicHalo(level: Float, active: Boolean) {
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 60),
        label = "imeMicLevel",
    )
    val shown = if (active) animated else level.coerceIn(0f, 1f)
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.size(132.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val min = minOf(size.width, size.height) / 2f
        val r = min * (0.42f + 0.28f * shown)
        drawCircle(
            color = color,
            radius = r * 1.25f,
            center = Offset(cx, cy),
            alpha = (16 + 40 * shown) / 255f,
        )
        drawCircle(
            color = color,
            radius = r,
            center = Offset(cx, cy),
            alpha = (45 + 90 * shown) / 255f,
        )
    }
}

@Composable
private fun ImeKeyRow(callbacks: ImeCallbacks) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ImeKey(
            iconRes = R.drawable.ic_keyboard_switch,
            contentDescription = stringResource(R.string.ime_cd_switch_keyboard),
            modifier = Modifier
                .width(52.dp)
                .padding(end = 8.dp),
            onClick = callbacks.onSwitchKeyboard,
        )
        ImeRepeatKey(
            iconRes = R.drawable.ic_space,
            contentDescription = stringResource(R.string.ime_cd_space),
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            onPress = callbacks.onSpace,
        )
        ImeKey(
            iconRes = R.drawable.ic_enter,
            contentDescription = stringResource(R.string.ime_cd_enter),
            modifier = Modifier
                .width(64.dp)
                .padding(end = 8.dp),
            onClick = callbacks.onEnter,
        )
        ImeRepeatKey(
            iconRes = R.drawable.ic_backspace,
            contentDescription = stringResource(R.string.ime_cd_backspace),
            modifier = Modifier.width(64.dp),
            onPress = callbacks.onBackspace,
        )
    }
}

@Composable
private fun ImeKeySurface(modifier: Modifier) = modifier
    .height(48.dp)
    .background(
        MaterialTheme.colorScheme.surfaceContainerHighest,
        RoundedCornerShape(12.dp),
    )

@Composable
private fun ImeKey(
    iconRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = ImeKeySurface(modifier)
            .clickable(role = Role.Button) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ImeRepeatKey(
    iconRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onPress: () -> Unit,
) {
    // The bg_ime_key ripple, fed by hand: the repeat runs on raw
    // pointer input, so the press interactions that drive the
    // indication are emitted from the press loop itself.
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = ImeKeySurface(modifier)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
                // TalkBack activation: the pointer path below is
                // invisible to accessibility, so the semantic click
                // fires the same single press.
                onClick { onPress(); true }
            }
            .indication(interactionSource, ripple())
            .repeatOnPress(
                initialDelayMs = REPEAT_INITIAL_DELAY_MS,
                intervalMs = REPEAT_INTERVAL_MS,
                interactionSource = interactionSource,
                action = onPress,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Press-and-hold key repeat — the Compose twin of
 * `installRepeatKey`'s `OnTouchListener`: fire once on DOWN, again
 * after [initialDelayMs], then every [intervalMs] until the pointer
 * leaves. `clickable` cannot express this (it fires on release), so
 * the behaviour runs on raw pointer input: the down change is
 * consumed in the initial pass so nothing else in the composition
 * reacts to the press, and the repeat is a deadline the event loop
 * waits on (`withTimeoutOrNull` around the next event), so no second
 * coroutine ever races the pointer scope. The press is also reported
 * to [interactionSource], so the key shows the same ripple the XML
 * keys got from `bg_ime_key`.
 */
private fun Modifier.repeatOnPress(
    initialDelayMs: Long,
    intervalMs: Long,
    interactionSource: MutableInteractionSource,
    action: () -> Unit,
): Modifier = pointerInput(action, interactionSource) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitPointerEvent(PointerEventPass.Initial)
            val change = down.changes.firstOrNull { it.changedToDown() } ?: continue
            change.consume()
            val press = PressInteraction.Press(change.position)
            interactionSource.tryEmit(press)
            action()
            // The repeater is a deadline, not a second coroutine:
            // await events until the next fire time, fire, advance
            // the deadline by the interval. A release (up or cancel —
            // either way no change stays pressed) ends the hold.
            var nextFireMs = android.os.SystemClock.uptimeMillis() + initialDelayMs
            var released = false
            while (!released) {
                val remainingMs = nextFireMs - android.os.SystemClock.uptimeMillis()
                if (remainingMs <= 0) {
                    action()
                    nextFireMs += intervalMs
                    continue
                }
                val event = withTimeoutOrNull(remainingMs) {
                    awaitPointerEvent(PointerEventPass.Initial)
                }
                if (event != null && event.changes.all { !it.pressed }) {
                    released = true
                }
            }
            interactionSource.tryEmit(PressInteraction.Release(press))
        }
    }
}
