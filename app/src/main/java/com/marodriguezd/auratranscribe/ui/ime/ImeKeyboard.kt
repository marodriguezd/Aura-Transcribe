package com.marodriguezd.auratranscribe.ui.ime

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.marodriguezd.auratranscribe.PromptProfiles
import com.marodriguezd.auratranscribe.ui.bubble.BubbleWaveform
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraStateAccent
import com.marodriguezd.auratranscribe.ui.components.AuraStateGeometry
import com.marodriguezd.auratranscribe.ui.components.AuraStateGrammar
import com.marodriguezd.auratranscribe.ui.components.AuraStateWordRegister
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleShape
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientBrush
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
 * - status row: status text (at rest — while the surface works
 *   the word moves to the state panel), the "AI Fix" switch
 *   (the layout's ProgressBar was never shown by the service —
 *   `updateUiState()` set it GONE unconditionally — so it is not
 *   rendered; that is parity, not an omission, and the dead chrome
 *   retired with the layout), and — since V6R — the cancel at the
 *   row's leading edge while a dictation works, symmetric with
 *   the toggle at its trailing edge (same callback, same
 *   visibility rule the action has always followed)
 * - the grown state panel, only while a dictation works: the
 *   status word at the protagonist register and the live waveform
 *   under it — since V6R the panel carries no actions of its own
 *   (the check was the record tap under another glyph and folded
 *   back into the record button's second tap; the cancel moved
 *   up to the status row)
 * - the dictation card with the live partial (`bg_dictation_card`)
 * - the record surface: level halo, record tile, hint
 * - the key row: switch keyboard / space / enter / backspace,
 *   the `bg_ime_key` surfaces of the View era
 *
 * Geometry comes from the layout and its drawables: 12 dp root
 * padding, keys 48 dp tall (`min_touch_target`), the record tile
 * 84 dp — a squircle since the approved visual reference
 * (2026-12-24) put every touchable in the exact superellipse;
 * it was a circle before — on Mountain's measured gradient at
 * rest (error while recording; its earlier flat fills — the
 * View era's muted `colorPrimaryContainer`, then V6R's vivid
 * `primary` — are its history). The status row rides in its own
 * glass sheet since the same reference (its header bar). Since
 * the visual phase's V6 (DV-6.8 · K1) the material is the house's
 * one surface: the bar itself is an [AuraSurface] sheet (the
 * floating tier), the partial card the same surface, and the keys
 * squircle pieces of it at the elevated tier — one material at
 * two depths, read by the tiers' hairlines, never by a second
 * material. Until wave 1 that surface was the house's tinted
 * glass; the monolith keeps the seats and drops the tint, the
 * veil and the sheen. Since V6R the window behind can be real
 * frosted glass: the IME window
 * is the service's own `SoftInputWindow`, its `LayoutParams` are
 * the service's to set, and the service applies the
 * `GlassBlurPolicy` verdict for this window kind to them (blur
 * behind where the platform offers cross-window blur, the tint
 * alone where it does not — the recipe is the same paint, only
 * the mechanism behind it differs; the application lives in the
 * service, never in this composition). While a dictation works,
 * the bar grows the state panel: the service's localised status
 * word takes the protagonist register over the live waveform.
 * Every behaviour (§11.5) is the P5 one's: same sections, same
 * callbacks, same repeat cadence, same funnel behind them.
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
    // The bar is one sheet of the house glass (DV-6.8 · K1): the
    // sections below keep the layout's geometry — the same 12 dp
    // padding, the same inset reading — inside the sheet, so the
    // window's height behaviour is the P5 one's; only the paint
    // under them changed, from the flat scheme surface to the
    // tinted-glass recipe.
    AuraSurface(modifier = modifier.fillMaxWidth(), tier = AuraSurfaceTier.MonolithFloating) {
        Column(
            modifier = Modifier.padding(
                start = 12.dp,
                top = 12.dp,
                end = 12.dp,
                bottom = 12.dp + with(density) { bottomBars.toDp() },
            ),
        ) {
            ImeStatusRow(state, callbacks)
            ImeRegisterRow(state, callbacks)
            if (state.statePanelVisible) {
                ImeStatePanel(state, audioLevel, windowVisible)
            }
            if (state.partialText.isNotEmpty()) {
                ImePartialCard(state.partialText)
            }
            ImeRecordSurface(state, audioLevel, windowVisible, callbacks)
            ImeKeyRow(callbacks)
        }
    }
}

@Composable
private fun ImeStatusRow(state: ImeUiState, callbacks: ImeCallbacks) {
    // The row rides in its own glass sheet since the approved
    // visual reference (2026-12-24): the header bar of its three
    // IME previews — the state word with its dot at the leading
    // edge, the AI Fix cluster at the trailing one. The bar is
    // the keys' quieter glass at the key squircle, one more
    // glass-on-glass piece of the same sheet. The reference's
    // model name and timer capsule are not painted: the state
    // carries neither (ImeUiState), and adding them is service
    // state work, not paint.
    AuraSurface(
        shape = AuraSquircleSmall,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.cancelVisible) {
                // The cancel's seat since V6R: the row's leading edge,
                // symmetric with the AI Fix toggle at its trailing
                // edge — Miguel's call from real use of 1.3.2 (the
                // panel's old slot sat beside the waveform, mid-panel).
                // Same callback, same visibility rule the action has
                // always followed (recording or result pending — the
                // panel's own rule, so the two still appear together).
                IconButton(onClick = callbacks.onCancel) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (state.statePanelVisible) {
                // While the surface works, the status word lives in
                // the grown panel below at the protagonist register
                // (DV-3); the row keeps the toggle cluster at the same
                // end of the same row, so no chrome moves — the word
                // swaps stage, by cut, per the DV-4 grammar.
                Spacer(Modifier.weight(1f))
            } else {
                Box(
                    Modifier
                        .padding(start = 8.dp)
                        .size(8.dp)
                        .background(
                            if (state.recordEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            CircleShape,
                        ),
                )
                Text(
                    text = state.statusText,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
            )
        }
    }
}


/**
 * The register selector (Miguel's proposal of 19 Dec 2026, built
 * 20 Dec): the four refinement registers as house chips, centred
 * in the panel under the status row — between the cancel's row and
 * the record surface — writing the active prompt profile through
 * the service, the Style screen's own write. A register only
 * shapes the refinement, so the rows follow the AI Fix switch:
 * while it is off the chips render dimmed and take no taps
 * ([ImeRegisterSelector.isEnabled]).
 *
 * The fourth register (Excited, piece F2-P2) outgrew the single
 * centred row: four natural-size chips plus their gaps measure
 * ~437 dp against the panel's ~370 dp, and the regenerated
 * screenshot golden showed the fourth chip squeezed into the
 * leftover ~64 dp with its label wrapped over three lines. The
 * seat is therefore two centred rows of two chips (a [FlowRow]
 * capped at two per row): every chip keeps its natural size in
 * every shipped language — the localised names run longer than
 * the English ones — at the cost of one chip height of panel.
 *
 * Finesse D2 verification (2026-12-23): the native segmented row
 * was weighed for this seat and the maintainer's spec stands —
 * these are centred natural-size chips by his 19 Dec design, and
 * the seat already rides the native FilterChip through AuraChip; a
 * full-width connected segmented control would be a different
 * component than the one he specified. Ratified as deliberate.
 */
@Composable
private fun ImeRegisterRow(state: ImeUiState, callbacks: ImeCallbacks) {
    val enabled = ImeRegisterSelector.isEnabled(state.ppChecked, state.ppEnabled)
    val description = stringResource(R.string.ime_register_selector)
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 2,
    ) {
        for (id in ImeRegisterSelector.REGISTERS) {
            AuraChip(
                label = stringResource(
                    when (id) {
                        PromptProfiles.FORMAL_ID -> R.string.pp_prompt_formal_name
                        PromptProfiles.CASUAL_ID -> R.string.pp_prompt_casual_name
                        PromptProfiles.EXCITED_ID -> R.string.pp_prompt_excited_name
                        else -> R.string.pp_prompt_very_casual_name
                    },
                ),
                selected = state.register == id,
                onClick = if (enabled) {
                    { callbacks.onRegisterSelected(id) }
                } else {
                    null
                },
            )
        }
    }
}

/**
 * The grown dictation panel (DV-3 · T3 + DV-4 · M3; reshaped by
 * V6R on Miguel's order from real use of 1.3.2): composed exactly
 * while a dictation is live or a result is in flight —
 * [ImeUiState.statePanelVisible] — and cut, never animated, in
 * and out. The panel is now the word and the signal alone: the
 * service's own localised status line at the protagonist register
 * the grammar assigns it (the word's presentation still comes
 * from [AuraStateGrammar] — register and accent — even though
 * this surface no longer composes the grammar's slotted panel),
 * and under it the live waveform, the bubble's ported
 * [BubbleWaveform], oversized for this stage: while recording it
 * dances with the voice (its bars are the level, so brightness
 * follows volume — the only motion on the surface, DV-4); while a
 * result is in flight the level is zero and the bar sleeps under
 * the word, dimmed, as the pill's BUSY glyph dims it.
 *
 * The grammar's fixed slots are gone from this surface (V6R,
 * Miguel's order superseding DV-4 here; the bubble's panel keeps
 * them untouched). The check went first in the audit: it was the
 * record surface's own tap under another glyph — the same
 * `onRecordTap` callback, whose recording branch is the service's
 * stop-and-process path — so removing it loses no function: the
 * record button's second tap is the stop, exactly as it always
 * was underneath. The cancel moved up to the status row's leading
 * edge (see [ImeStatusRow]). The record surface below keeps its
 * whole-surface tap, its halo and its hint exactly as before.
 */
@Composable
private fun ImeStatePanel(
    state: ImeUiState,
    audioLevel: Float,
    windowVisible: Boolean,
) {
    val presentation = AuraStateGrammar.presentation(state.workState())
    val wordStyle = when (presentation.wordRegister) {
        AuraStateWordRegister.QUIET -> MaterialTheme.typography.titleMedium
        AuraStateWordRegister.PROTAGONIST -> AuraT3Type.StateWord
    }
    val wordColor = when (presentation.accent) {
        AuraStateAccent.QUIET -> MaterialTheme.colorScheme.onSurfaceVariant
        AuraStateAccent.PRIMARY -> MaterialTheme.colorScheme.primary
        AuraStateAccent.SECONDARY -> MaterialTheme.colorScheme.secondary
        AuraStateAccent.TERTIARY -> MaterialTheme.colorScheme.tertiary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .heightIn(min = AuraStateGeometry.PanelMinHeight),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = state.statusText, style = wordStyle, color = wordColor)
        Spacer(Modifier.height(AuraStateGeometry.WordSignalSpacing))
        BubbleWaveform(
            level = audioLevel,
            dimmed = !state.recording,
            active = windowVisible && state.recording,
            recording = state.recording,
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
        )
    }
}

@Composable
private fun ImePartialCard(partialText: String) {
    val scrollState = rememberScrollState()
    // fullScroll(FOCUS_DOWN) after every partial: stay pinned to the
    // newest words, as the ScrollView does today.
    LaunchedEffect(partialText) {
        scrollState.scrollTo(scrollState.maxValue)
    }
    // The dictation card in the bar's own glass (it was
    // `bg_dictation_card`: a flat container fill at 28 dp with an
    // outline hairline — the recipe's tint and edge are its V6
    // spelling, at the furniture squircle).
    AuraSurface(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(bottom = 4.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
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
        // The record button's state paint: since V6R it is the
        // panel's only working action — green, tap, red, tap,
        // green, and the second tap is the stop-and-process the
        // panel's removed check used to spell out. At rest the
        // polish pass (audit §2 · E1) gives it Mountain's measured
        // primary surface — the left-to-right gradient sampled
        // from its rendered captures, never a flat fill — with
        // the dark `onPrimary` content Mountain puts on that
        // gradient. While recording the flat error red and
        // `onError` stand exactly as they were: state semantics,
        // not skin, and Mountain has no counterpart to measure.
        val iconColor =
            if (state.recording) MaterialTheme.colorScheme.onError
            else MaterialTheme.colorScheme.onPrimary
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(AuraSquircleShape(24.dp))
                .then(
                    if (state.recording) {
                        Modifier.background(MaterialTheme.colorScheme.error)
                    } else {
                        Modifier.background(PrimaryGradientBrush)
                    },
                ),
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

/**
 * One key of the bar: a squircle piece of the bar's own surface
 * (DV-6.8 · K1 — the one-material detail the piece had to
 * resolve). The key is an [AuraSurface] at the elevated tier
 * with the key squircle ([AuraSquircleSmall]): over the bar's
 * floating sheet the second layer steps the tone once, and the
 * piece is read by its tier's 1 dp hairline — never by a second
 * material or a foreign colour. The press feedback lives inside
 * the surface, so the ripple is clipped by the squircle like
 * the paint is. 48 dp tall, as the keys have always been
 * (`min_touch_target`).
 */
@Composable
private fun ImeKeyGlass(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    AuraSurface(
        modifier = modifier.height(48.dp),
        shape = AuraSquircleSmall,
        content = content,
    )
}

@Composable
private fun ImeKey(
    iconRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    ImeKeyGlass(modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
    ImeKeyGlass(modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
