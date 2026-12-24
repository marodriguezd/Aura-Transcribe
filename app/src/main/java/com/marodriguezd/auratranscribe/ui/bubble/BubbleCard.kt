package com.marodriguezd.auratranscribe.ui.bubble

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraGlassSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.GlassStrength

/** The card's way back into the service: one lambda per control, wired
 * by the service to the same handlers the View-era listeners called. */
class BubbleCardCallbacks(
    val onStop: () -> Unit,
    val onMoreToggle: () -> Unit,
    val onTutorialDismiss: () -> Unit,
    val onPpChange: (Boolean) -> Unit,
    val onModeClick: () -> Unit,
    val onCancelClick: () -> Unit,
    val onCloseClick: () -> Unit,
    val onRecordRowClick: () -> Unit,
    val onInsertClick: () -> Unit,
)

/**
 * The expanded card as a pure composable — the panel half of
 * `overlay_floating_dictation.xml`, driven by [BubbleCardState].
 *
 * Layout parity with the XML: 12 dp padding, a 48 dp header row
 * (status dot · waveform · status text · stop/progress slot ·
 * chevron), the first-use tutorial block, the action strip
 * (post-processing switch · mode · cancel · close), the record row
 * and the Insert button. The surface itself is the visual phase's
 * tinted glass since V5 (B1 · Cápsula de cristal) — the same
 * material as the pill, grown: [AuraGlassSurface] with the
 * furniture squircle and the recipe's edge in place of
 * `bg_floating_card` (surfaceContainerHighest, 24 dp corners,
 * 1 dp outlineVariant hairline), at the same level-4 elevation.
 * The surface alpha the service pushes no longer multiplies the
 * paint; it selects the glass strength (see [glassStrengthFor]),
 * so the blur coupling `OverlayTheming` computes survives the
 * material change.
 *
 * Behaviour parity (§11.1): the header stop is visible exactly while
 * [BubbleCardState.recording]; the status and hint lines are the
 * polite live regions TalkBack follows, as their TextViews were; and
 * there is NO transcript text anywhere — the state type has no field
 * that could carry it, so the card can only ever show status,
 * waveform and actions.
 */
@Composable
fun BubbleCard(
    state: BubbleCardState,
    level: Float,
    waveformActive: Boolean,
    callbacks: BubbleCardCallbacks,
    modifier: Modifier = Modifier,
) {
    AuraGlassSurface(
        strength = glassStrengthFor(state.surfaceAlpha),
        shadowElevation = 8.dp,
        modifier = modifier,
    ) {
        Column(Modifier.padding(12.dp)) {
            HeaderRow(state, level, waveformActive, callbacks)
            if (state.tutorialVisible) {
                TutorialBlock(callbacks)
            }
            if (state.stripExpanded) {
                ActionStrip(state, callbacks)
            }
            if (state.recordRowVisible) {
                RecordRow(state, callbacks)
            }
            if (state.insertVisible) {
                // The card's one full-width action wears
                // Mountain's button register on the house
                // squircle, as on AuraButton: solid primary
                // with onPrimary content. It briefly wore
                // the dark container (VC-1, 2026-12-19)
                // until RF-2's measurement showed that pair
                // is Mountain's selection register, not its
                // buttons', and the maintainer decided the
                // ordinary button (option A, 2026-12-19).
                Button(
                    onClick = callbacks.onInsertClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .heightIn(min = 48.dp),
                    shape = AuraSquircleSmall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(stringResource(R.string.floating_action_insert))
                }
            }
        }
    }
}

/**
 * The card's glass strength, translated from the surface alpha the
 * service pushes ([BubbleCardState.surfaceAlpha] —
 * `OverlayTheming.cardSurfaceAlpha`'s blur-coupled verdict): with
 * cross-window blur live (192) the glass goes [GlassStrength.Subtle]
 * and lets the blur do the legibility work; against the bare scrim
 * (240, and the not-yet-expanded 255) it goes [GlassStrength.Strong].
 * The two strengths sit within a point of the alphas they replace
 * (192/255 ≈ 0.75 against Subtle's 0.74; 240/255 ≈ 0.94 against
 * Strong's 0.93), so the coupling the service computes — lighter
 * with blur, near-opaque without — survives the material change.
 */
private fun glassStrengthFor(surfaceAlpha: Int): GlassStrength =
    if (surfaceAlpha <= 200) GlassStrength.Subtle else GlassStrength.Strong

@Composable
private fun HeaderRow(
    state: BubbleCardState,
    level: Float,
    waveformActive: Boolean,
    callbacks: BubbleCardCallbacks,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(48.dp),
    ) {
        Box(
            Modifier
                .padding(start = 6.dp)
                .size(8.dp)
                .background(
                    if (state.recording) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    CircleShape,
                ),
        )
        BubbleWaveform(
            level = level,
            dimmed = false,
            active = waveformActive,
            recording = state.recording,
            modifier = Modifier
                .padding(start = 10.dp)
                .size(width = 28.dp, height = 18.dp),
        )
        Text(
            text = state.statusText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp, end = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (state.progressVisible) {
                // The approved reference's processing paint
                // (2026-12-24): the gathering glow, not a generic
                // spinner — the same core the pill's busy slot
                // wears, in the primary voice.
                ProcessingGlow(
                    color = MaterialTheme.colorScheme.primary,
                    boxSize = 20.dp,
                    coreSize = 10.dp,
                )
            }
            if (state.recording) {
                // The header stop (§11.1): on screen exactly while a
                // session is recording — derived from the state field,
                // never stored separately, so it cannot drift.
                IconButton(onClick = callbacks.onStop) {
                    Icon(
                        painter = painterResource(R.drawable.ic_stop),
                        contentDescription = stringResource(R.string.action_stop),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        val chevronRotation by animateFloatAsState(
            targetValue = state.chevronRotation,
            animationSpec = if (state.chevronAnimated) tween(200) else snap(),
            label = "chevronRotation",
        )
        IconButton(onClick = callbacks.onMoreToggle) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(R.string.floating_action_more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(chevronRotation),
            )
        }
    }
}

@Composable
private fun TutorialBlock(callbacks: BubbleCardCallbacks) {
    Column(
        Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp),
    ) {
        Text(
            text = stringResource(R.string.floating_tutorial_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.floating_tutorial_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        TextButton(
            onClick = callbacks.onTutorialDismiss,
            modifier = Modifier
                .align(Alignment.End)
                .heightIn(min = 48.dp),
            shape = AuraSquircleSmall,
        ) {
            Text(stringResource(R.string.floating_tutorial_dismiss))
        }
    }
}

@Composable
private fun ActionStrip(state: BubbleCardState, callbacks: BubbleCardCallbacks) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp),
    ) {
        Switch(
            checked = state.ppChecked,
            onCheckedChange = callbacks.onPpChange,
            enabled = state.ppEnabled,
            modifier = Modifier.padding(start = 4.dp),
        )
        Text(
            text = stringResource(R.string.ime_ai_fix_toggle),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp),
        )
        Spacer(Modifier.weight(1f))
        TextButton(
            onClick = callbacks.onModeClick,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = AuraSquircleSmall,
        ) {
            Text(
                text = stringResource(
                    if (state.expandedMode) {
                        R.string.floating_bubble_mode_compact
                    } else {
                        R.string.floating_bubble_mode_expanded
                    }
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.cancelVisible) {
            TextButton(
                onClick = callbacks.onCancelClick,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = AuraSquircleSmall,
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        IconButton(onClick = callbacks.onCloseClick) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.action_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun RecordRow(state: BubbleCardState, callbacks: BubbleCardCallbacks) {
    val context = LocalContext.current
    val animationsAllowed = remember(context) { waveformAnimationsAllowed(context) }
    val pulseScale = if (state.recording && animationsAllowed) {
        val transition = rememberInfiniteTransition(label = "recordPulse")
        val scale by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(600),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "recordPulseScale",
        )
        scale
    } else {
        1f
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .heightIn(min = 48.dp)
            .clickable(onClick = callbacks.onRecordRowClick)
            .padding(start = 4.dp, end = 12.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(44.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .background(
                        if (state.recording) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        CircleShape,
                    ),
            )
            Icon(
                painter = painterResource(
                    if (state.headsetIcon) R.drawable.ic_headset else R.drawable.ic_mic
                ),
                contentDescription = null,
                tint = if (state.recording) {
                    MaterialTheme.colorScheme.onError
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = state.hintText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
