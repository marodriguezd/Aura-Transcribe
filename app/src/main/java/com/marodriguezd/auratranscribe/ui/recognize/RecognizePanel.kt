package com.marodriguezd.auratranscribe.ui.recognize

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.bubble.BubbleWaveform
import com.marodriguezd.auratranscribe.ui.components.AuraSecondaryButton
import com.marodriguezd.auratranscribe.ui.theme.AuraAcousticChamber
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraHeadlineFamily
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextDark
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceSubDark
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBadge
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBlock
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleShape
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.theme.StatusPillSurfaceDark

/** §3.11's header register for this seat: the state word in Syne
 * at 22 sp — the panel's own size, below the protagonist register
 * the in-app panels use. */
private val RecognizeStateWord = TextStyle(
    fontFamily = AuraHeadlineFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 22.sp,
    lineHeight = 28.sp,
    letterSpacing = (-0.2).sp,
)

/**
 * The dictation popup's panel, composed (§3.11, Fase B of the
 * approved migration — §4.2): the seat the classic layout and the
 * Lamé drawable bridge (Fase A, wave 2) held until this wave.
 *
 * The panel is the design's recommended invariant member:
 * monolithic #242E33 in both schemes (the popup is an overlay
 * called from other apps, like the bubble — and Fase A already
 * shipped this dark register in both schemes through the
 * drawable). The host therefore dresses the composition in the
 * dark theme outright, and the panel is an [AuraSurface] at the
 * floating tier with the seat's 16 dp shadow, anchored to the
 * bottom of the translucent window with the layout's 16 dp
 * margin, over the same system-bars + cutout inset reading the
 * classic root took.
 *
 * Inside, §3.11's composition: the header — the state word in
 * Syne at 22 sp, accented by the state grammar (§2.6: primary
 * while listening, the processing mint while a result is in
 * flight, the quiet on-surface otherwise) and the language tag
 * on the status-pill surface (its content rule is
 * [RecognizeLanguageTag]'s) — and the acoustic row: the cancel
 * tile (48 dp, the bubble family's cancel seat), the concentric
 * acoustic chamber at 56 dp with the shared [BubbleWaveform] at
 * the fixed geometry §2.6 fixes for the listening seats (11 bars,
 * the centre visor's measurements; §3.11's own numbers for this
 * seat), and the confirm tile in the affirmative family — which,
 * while a result is processed, takes the grammar's busy register
 * (§2.6 REFINING: the deep #1E2D27 with the muted glyph, layout
 * stable). The chamber's well follows §2.3's row for this panel:
 * inset 8 dp, exponent 3.5.
 *
 * Behaviour is the activity's, untouched: a tap anywhere outside
 * the two tiles is the old root tap (stop and deliver — the tiles
 * consume their own taps first, as the classic close button did),
 * and the panel's paint carries no other gestures. One classic
 * element has no seat in §3.11's closed composition and retires
 * with the layout: the record well's mic/headset glyph — the
 * chamber's waveform is this surface's listening readout now, and
 * the route glyph keeps its seats on the IME record surface and
 * the Settings mic test.
 *
 * The permission presentations are the state grammar's too
 * (§2.6, the R-05 correction — [RecognizePermissionUiState]):
 * while the system prompt is open the panel waits in the quiet
 * READY register, never anticipating the error; denied, it
 * settles on the ERROR register — the brief permission header
 * in Syne tinted with the error text colour over the
 * explanatory body in Inter `bodyMedium` on the subdued
 * on-surface step, the chamber and the confirm tile withdrawn
 * (nothing here can be confirmed, and no live bars may pretend
 * a session exists), leaving the close tile and the direct
 * way out to the system settings the body names.
 */
@Composable
fun RecognizePanel(
    statusText: String,
    level: Float,
    recording: Boolean,
    processing: Boolean,
    languageTag: String?,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    permissionState: RecognizePermissionUiState =
        RecognizePermissionUiState.NONE,
    onOpenSettings: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.systemBars.union(WindowInsets.displayCutout)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onConfirm() },
    ) {
        AuraSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            tier = AuraSurfaceTier.MonolithFloating,
            shadowElevation = 16.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when (permissionState) {
                            RecognizePermissionUiState.DENIED ->
                                stringResource(
                                    R.string.rec_mic_permission_title
                                )
                            RecognizePermissionUiState.PROMPTING ->
                                stringResource(R.string.status_ready)
                            RecognizePermissionUiState.NONE -> statusText
                        },
                        modifier = Modifier.weight(1f),
                        style = RecognizeStateWord,
                        color = when (permissionState) {
                            RecognizePermissionUiState.DENIED ->
                                ErrorTextDark
                            RecognizePermissionUiState.PROMPTING ->
                                MaterialTheme.colorScheme.onSurfaceVariant
                            RecognizePermissionUiState.NONE -> when {
                                recording ->
                                    MaterialTheme.colorScheme.primary
                                processing ->
                                    MaterialTheme.colorScheme.secondary
                                else ->
                                    MaterialTheme.colorScheme.onSurface
                            }
                        },
                    )
                    if (languageTag != null) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(StatusPillSurfaceDark, AuraSquircleBadge)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = languageTag,
                                color = AuraBubbleTokens.BrandSecondary,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (permissionState == RecognizePermissionUiState.DENIED) {
                    RecognizePermissionDeniedBody(
                        onCancel = onCancel,
                        onOpenSettings = onOpenSettings,
                    )
                } else {
                    RecognizeAcousticRow(
                        level = level,
                        recording = recording,
                        processing = processing,
                        onCancel = onCancel,
                        onConfirm = onConfirm,
                    )
                }
            }
        }
    }
}

/** The panel's acoustic row (§3.11): the cancel tile, the
 * concentric chamber with the shared waveform, and the confirm
 * tile — the session's working face, shown in every state but
 * the denied one. */
@Composable
private fun RecognizeAcousticRow(
    level: Float,
    recording: Boolean,
    processing: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecognizeActionTile(
            containerColor = AuraBubbleTokens.SurfaceCancel,
            borderColors = AuraBubbleTokens.BorderCancel,
            glyphRes = R.drawable.ic_close,
            glyphTint = AuraBubbleTokens.CancelGlyph,
            contentDescription = stringResource(R.string.action_close),
            onClick = onCancel,
        )
        Spacer(Modifier.width(12.dp))
        AuraAcousticChamber(
            modifier = Modifier
                .weight(1f)
                .height(56.dp),
            wellInset = 8.dp,
            outerShape = AuraSquircleBlock,
            wellShape = AuraSquircleShape(28.dp, 3.5f),
        ) {
            BubbleWaveform(
                level = level,
                dimmed = processing,
                active = recording,
                recording = recording,
                barColor = if (processing) {
                    AuraDesignTokens.Acoustic.ProcessingGlow
                } else {
                    AuraBubbleTokens.BrandPrimary
                },
                barCount = AuraBubbleTokens.WaveBarCount,
                barWidth = AuraBubbleTokens.WaveBarWidth,
                barGap = AuraBubbleTokens.WaveBarGap,
                minBarHeight = AuraBubbleTokens.WaveMinBarHeight,
                maxBarHeight = AuraBubbleTokens.WaveMaxBarHeight,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(
                        AuraBubbleTokens.WaveWidth,
                        AuraBubbleTokens.WaveHeight,
                    ),
            )
        }
        Spacer(Modifier.width(12.dp))
        RecognizeActionTile(
            containerColor = if (processing) {
                AuraBubbleTokens.SurfaceConfirmBusy
            } else {
                AuraBubbleTokens.SurfaceConfirm
            },
            borderColors = if (processing) {
                AuraBubbleTokens.BorderConfirmBusy
            } else {
                AuraBubbleTokens.BorderConfirm
            },
            glyphRes = R.drawable.ic_check,
            glyphTint = if (processing) {
                AuraBubbleTokens.ConfirmGlyphBusy
            } else {
                AuraBubbleTokens.ConfirmGlyph
            },
            contentDescription = stringResource(R.string.action_stop),
            onClick = onConfirm,
        )
    }
}

/** The denied state's body (§2.6's ERROR register): the
 * explanatory text in Inter `bodyMedium` on the subdued
 * on-surface step under the header's error-tinted word, then
 * the only two actions the state owns — the close tile at its
 * seat and the direct way out to the system settings where
 * the permission can be granted. No chamber, no confirm tile:
 * there is no session to confirm. */
@Composable
private fun RecognizePermissionDeniedBody(
    onCancel: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Text(
        text = stringResource(R.string.rec_mic_permission_required),
        style = MaterialTheme.typography.bodyMedium,
        color = OnSurfaceSubDark,
    )
    Spacer(Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecognizeActionTile(
            containerColor = AuraBubbleTokens.SurfaceCancel,
            borderColors = AuraBubbleTokens.BorderCancel,
            glyphRes = R.drawable.ic_close,
            glyphTint = AuraBubbleTokens.CancelGlyph,
            contentDescription = stringResource(R.string.action_close),
            onClick = onCancel,
        )
        Spacer(Modifier.weight(1f))
        AuraSecondaryButton(onClick = onOpenSettings) {
            Text(
                text = stringResource(
                    R.string.rec_mic_permission_settings
                ),
            )
        }
    }
}

/** One of the panel's two action tiles: the bubble family's
 * 48 dp squircle seat (§2.3: the small squircle at its tile
 * size), painted flat with its semantic hairline — the same
 * recipe the pill's tiles wear. */
@Composable
private fun RecognizeActionTile(
    containerColor: Color,
    borderColors: List<Color>,
    glyphRes: Int,
    glyphTint: Color,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .background(containerColor, AuraSquircleSmall)
            .border(1.dp, Brush.verticalGradient(borderColors), AuraSquircleSmall)
            .clip(AuraSquircleSmall)
            .clickable(role = Role.Button) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(glyphRes),
            contentDescription = contentDescription,
            tint = glyphTint,
            modifier = Modifier.size(18.dp),
        )
    }
}
