package com.marodriguezd.auratranscribe.ui.bubble

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraSwitch
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleCardExp
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleCardWell
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceSubDark

/** The card's way back into the service: one lambda per control, wired
 * by the service to the same handlers the View-era listeners called. */
class BubbleCardCallbacks(
    val onStop: () -> Unit,
    val onMoreToggle: () -> Unit,
    val onTutorialDismiss: () -> Unit,
    val onPpChange: (Boolean) -> Unit,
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
 * and the Insert button. The surface was the visual phase's
 * tinted glass from V5, then wave 1's opaque MonolithFloating;
 * wave 4 completes the card's Ruta B integration (audit D-33):
 * the body is the bubble family's bezel — #242E33, the floating
 * tier's dark member and the overlay invariant of §2.2 — on the
 * expanded-card squircle, ringed by the family's outer hairline
 * under the 16 dp dual shadow, painted through [BubbleSurface],
 * the window's own dispatch-transparent chain; and the header
 * row sits in the acoustic well band, the card's listening seat.
 * Every colour inside is a family literal, invariant across
 * schemes like the pill's — an overlay does not know the app
 * beneath it. The Insert action is the kit's [AuraButton] (the
 * deep affirmative register) and the strip's switch the kit's
 * [AuraSwitch]. The blur-coupled surface alpha the service used
 * to push into the state is retired with the window's blur:
 * the card is opaque and [BubbleCardState] carries no alpha.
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
    BubbleSurface(
        shape = AuraSquircleCardExp,
        color = AuraBubbleTokens.BezelBase,
        shadowElevation = AuraDesignTokens.Elevation.DialogAndCard,
        spotColor = AuraBubbleTokens.SpotShadowColor,
        ambientColor = AuraBubbleTokens.AmbientShadowColor,
        border = BorderStroke(
            AuraBubbleTokens.BorderWidth,
            Brush.verticalGradient(AuraBubbleTokens.BorderOuter),
        ),
        modifier = modifier,
    ) {
        Column(Modifier.padding(12.dp)) {
            // The acoustic header band: the well sunk into the
            // card's bezel — the well fill and its carved bevel
            // on the header squircle (§2.3's CardExp row), the
            // well's radial micro-ambience over the fill (the
            // same confined glow the pill's chamber and the
            // house chamber paint in their wells: the primary
            // at 9 % in the centre, gone by 72 % of the band's
            // short-side radius), and the header row inside at
            // its standing 48 dp.
            Box(
                Modifier
                    .background(
                        AuraBubbleTokens.WellSurface,
                        AuraSquircleCardWell,
                    )
                    .border(
                        BorderStroke(
                            AuraBubbleTokens.BorderWidth,
                            Brush.verticalGradient(
                                AuraBubbleTokens.BorderWellBevel
                            ),
                        ),
                        AuraSquircleCardWell,
                    )
                    .clip(AuraSquircleCardWell)
                    .drawBehind {
                        val radius = size.minDimension / 2f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to AuraBubbleTokens.WellGlowCenter,
                                    0.72f to Color.Transparent,
                                ),
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )
                    },
            ) {
                HeaderRow(state, level, waveformActive, callbacks)
            }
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
                // The card's one full-width action is the kit's
                // primary button: the deep affirmative register
                // the language fixes for the CTA (§2.1), which
                // the Ruta B table also names for this seat
                // (#224434 / #C4EEB2). The bright primary pair it
                // wore before wave 4 was Mountain's selection
                // register, not its buttons' (RF-2, 2026-12-19).
                AuraButton(
                    onClick = callbacks.onInsertClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.floating_action_insert))
                }
            }
        }
    }
}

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
                        AuraBubbleTokens.BrandPrimary
                    } else {
                        AuraBubbleTokens.CancelGlyph
                    },
                    CircleShape,
                ),
        )
        BubbleWaveform(
            level = level,
            dimmed = false,
            active = waveformActive,
            recording = state.recording,
            barColor = if (state.recording) {
                AuraBubbleTokens.BrandPrimary
            } else {
                AuraBubbleTokens.CancelGlyph
            },
            modifier = Modifier
                .padding(start = 10.dp)
                .size(width = 28.dp, height = 18.dp),
        )
        Text(
            text = state.statusText,
            style = MaterialTheme.typography.labelLarge,
            color = OnSurfaceSubDark,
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
                // spinner — the card header keeps this core; the
                // pill's busy paint moved into its centre visor
                // with Ruta B (2026-12-27).
                ProcessingGlow(
                    color = AuraBubbleTokens.BrandSecondary,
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
                        tint = AuraBubbleTokens.ErrorDot,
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
                tint = AuraBubbleTokens.CancelGlyph,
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
            color = AuraBubbleTokens.CentreGlyph,
        )
        Text(
            text = stringResource(R.string.floating_tutorial_body),
            style = MaterialTheme.typography.bodySmall,
            color = OnSurfaceSubDark,
            modifier = Modifier.padding(top = 4.dp),
        )
        TextButton(
            onClick = callbacks.onTutorialDismiss,
            modifier = Modifier
                .align(Alignment.End)
                .heightIn(min = 48.dp),
            shape = AuraSquircleSmall,
        ) {
            Text(
                text = stringResource(R.string.floating_tutorial_dismiss),
                color = AuraBubbleTokens.BrandPrimary,
            )
        }
    }
}

@Composable
private fun ActionStrip(state: BubbleCardState, callbacks: BubbleCardCallbacks) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp),
    ) {
        AuraSwitch(
            checked = state.ppChecked,
            onCheckedChange = callbacks.onPpChange,
            enabled = state.ppEnabled,
            modifier = Modifier.padding(start = 4.dp),
        )
        Text(
            text = stringResource(R.string.ime_ai_fix_toggle),
            style = MaterialTheme.typography.labelMedium,
            color = OnSurfaceSubDark,
            modifier = Modifier.padding(end = 10.dp),
        )
        Spacer(Modifier.weight(1f))
        if (state.cancelVisible) {
            TextButton(
                onClick = callbacks.onCancelClick,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = AuraSquircleSmall,
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = AuraBubbleTokens.ErrorDot,
                )
            }
        }
        IconButton(onClick = callbacks.onCloseClick) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.action_close),
                tint = AuraBubbleTokens.CancelGlyph,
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
            // The record key is a squircle of the family since
            // wave 4 (the circle of the View era is retired with
            // the rest of §6's circular touchables): at rest the
            // deep affirmative plane, while recording the
            // contained coral register — the stop affordance in
            // the family's destructive tones, its pulse unmoved.
            Box(
                Modifier
                    .size(44.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .background(
                        if (state.recording) {
                            AuraBubbleTokens.DismissSurface
                        } else {
                            AuraBubbleTokens.SurfaceConfirm
                        },
                        AuraSquircleChip,
                    ),
            )
            Icon(
                painter = painterResource(
                    if (state.headsetIcon) R.drawable.ic_headset else R.drawable.ic_mic
                ),
                contentDescription = null,
                tint = if (state.recording) {
                    AuraBubbleTokens.DismissGlyph
                } else {
                    AuraBubbleTokens.ConfirmGlyph
                },
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = state.hintText,
            style = MaterialTheme.typography.bodySmall,
            color = OnSurfaceSubDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
