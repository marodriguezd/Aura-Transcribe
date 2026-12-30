package com.marodriguezd.auratranscribe.ui.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.OverlayPillPolicy
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.WaveformEnvelope
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBubble
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleCapsule
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleShape

/**
 * The floating bubble's pill as a pure composable.
 *
 * Renders exactly the two surfaces `FloatingOverlayService` painted
 * in the View era from `overlay_floating_dictation.xml`:
 *
 *  - the resting square (56 dp, the Aura mark at 26 dp, corner
 *    badges for a waiting transcript and a missing accessibility
 *    service) — plus, only while the M8 copy window runs, the copy
 *    action tile at its left, in the capsule tiles' register, and
 *  - the active three-piece capsule ([X] tile · centre pill · [✓] /
 *    busy tile, 48 dp pieces, 8 dp gaps, 8 dp shadow margin around
 *    the row — the window keeps the margin so the elevation shadows
 *    are not clipped, exactly as the XML root's padding does). The
 *    pieces were circles in the XML era; the approved visual
 *    reference (2026-12-24) puts every touchable in the exact
 *    squircle, and its processing state carries no generic spinner
 *    — under Ruta B the busy slot's paint is the dimmed check and
 *    the glow lives inside the centre visor ([ChamberGlow]), while
 *    the policy still decides the slot itself. The reference's
 *    timer inside the centre pill stays out — this surface paints
 *    no text, by the parity rule below and §11.1.
 *
 * Parity notes, by construction:
 *
 *  - NO transcript text: the only strings are the content
 *    descriptions (the same four `floating_bubble_*` resources
 *    `updatePillDescription` picks between, chosen by the same
 *    glyph/announcement pair). No `Text` composable exists here.
 *  - NO gesture handling on the pill body: drag, tap and
 *    hold-to-talk stay in the service's `PillTouchListener`,
 *    attached to the host view exactly as it is attached to today's
 *    root view — it drives the window params, not the painted
 *    content. The only pointer consumers inside the composition are
 *    the two action tiles' `clickable`, mirroring today's clickable
 *    circle wrappers (they consume their own taps; the root
 *    listener never sees them). That fall-through only holds
 *    because the painted surfaces are [BubbleSurface] (the chamber,
 *    the tiles and the badges), never Material3 `Surface`: a
 *    `Surface` installs a pointer-input node over its whole area,
 *    the host view then claims every touch as
 *    dispatched-to-composition, and the root listener starves
 *    (the 1.3.0 tap failure — see [BubbleSurface]).
 *  - The waveform is the REAL one: [BubbleWaveform] runs the same
 *    [WaveformEnvelope] math and frame rules as the original
 *    `WaveformView.onDraw` (the View-era original, removed in the
 *    escoba — its last version lives in git history), fed by the
 *    same level values. The centre visor's bar geometry is the
 *    seed's fixed 11-bar drawing (see the fidelity note below);
 *    the envelope's targets and weights are count-parameterised,
 *    so the shaping the level drives is unchanged.
 *
 * **The material since the maintainer's Ruta B verdict
 * (2026-12-27).** The pill no longer wears the tinted glass: on
 * device the translucent recipe washed the resting square out over
 * light apps and its matte veil composed into the whitish inner
 * patch behind the mark. Ruta B — the «cámara acústica
 * concéntrica» of the Neon proposal the maintainer chose — makes
 * that interior deliberate: the surfaces where Aura *listens* (the
 * resting square, the active centre) are a chamber: an opaque
 * matte bezel ([AuraBubbleTokens.BezelBase]) with a 1 dp light
 * hairline, framing a sunken well ([AuraBubbleTokens.WellSurface])
 * inset 4,5 dp, its carved bevel ring at 5,0 dp and a Verdigrís
 * micro-glow confined to the well; the action tiles are flat
 * single planes in the same family, the confirm tile a deeper
 * green of it — never the saturated scheme primary that used to
 * break the family. Every colour is a literal token
 * ([AuraBubbleTokens]), invariant across schemes: an overlay does
 * not know the luminance of the app beneath it. Shadows are the
 * proposal's tinted 12 dp pair, where the old 6 dp default-black
 * shadow all but vanished on light backgrounds. Since wave 4
 * the rest of the window wears the same family: the expanded
 * card is this bezel with the well as its header band, and the
 * dismiss target is the family's contained coral squircle — no
 * glass and no scrim paint remain anywhere in the window, and
 * the target's hover feedback (the growth, the glyph's rise to
 * full alpha) is the View era's, re-painted.
 *
 * Fidelity to the proposal (audit D-34): the per-piece Lamé
 * exponents are literal — the resting chamber rides
 * [AuraSquircleBubble] (n = 3,8) with its well at n = 3,6, the
 * centre capsule rides [AuraSquircleCapsule] (n = 3,2) with
 * its visor at n = 3,1, and the action tiles draw at n = 3,7,
 * each at the proposal's radii on the house curve family of
 * `Shapes.kt`; and the centre wave is drawn at the seed's
 * fixed geometry (11 bars of 3,0 dp, 4,0 dp gaps, heights
 * 7–24 dp, centred in the visor) over the [WaveformEnvelope]
 * shaping math; and the resting mark renders at the seed's
 * 3,1 dp stroke in its 26 dp box, through the bubble-weight
 * cut of the brand asset (`ic_aura_mark_bubble` — the base
 * asset's 2,4 stroke is the hero's own §2.6 weight at 56 dp
 * and renders only 2,6 dp here). What remains a transfer,
 * stated plainly: the mark's drawing itself. The house A of
 * five bars with its crossbar split is the app-wide asset
 * (§3.21 seam 5 fixes one mark geometry for every seat, its
 * weights calibrated per size); the proposal's mark is a
 * different drawing of the five bars — plain, midline-
 * centred, heights [8,5, 16,5, 25, 16, 9,5] dp, gap 2,6 dp —
 * and adopting it is a brand redraw, not a fidelity fix, so
 * it stays for the maintainer to rule on. The card header's
 * miniature wave is not the seed's seat and keeps the
 * envelope port's 9-bar geometry, as does the IME strip;
 * and the card's layout stays content-sized against the
 * proposal's nominal 236 × 174 dp.
 * Geometry, glyph precedence and badge logic are §11.1's and
 * do not move.
 */
@Composable
fun BubblePill(
    state: BubblePillState,
    level: Float,
    onCancel: () -> Unit = {},
    onConfirm: () -> Unit = {},
    onCopy: () -> Unit = {},
    waveformActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(
        when {
            state.glyph == OverlayPillPolicy.Glyph.BUSY -> R.string.floating_bubble_processing
            state.glyph == OverlayPillPolicy.Glyph.PASTE -> R.string.floating_bubble_paste
            state.glyph == OverlayPillPolicy.Glyph.WARNING -> R.string.floating_bubble_no_accessibility
            state.glyph == OverlayPillPolicy.Glyph.MARK ->
                when (state.announcement) {
                    OverlayPillPolicy.RestingAnnouncement.PASTE -> R.string.floating_bubble_paste
                    OverlayPillPolicy.RestingAnnouncement.NO_ACCESSIBILITY ->
                        R.string.floating_bubble_no_accessibility
                    else -> R.string.floating_bubble_description
                }
            else -> R.string.floating_bubble_description
        }
    )
    Box(
        modifier
            .padding(8.dp)
            .semantics { contentDescription = description }
    ) {
        if (state.restingSurface) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.copyAction != OverlayPillPolicy.CopyAction.HIDDEN) {
                    CopyCircle(
                        copied = state.copyAction == OverlayPillPolicy.CopyAction.COPIED,
                        onClick = onCopy,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                RestingSquare(state)
            }
        } else {
            ActiveCapsule(state, level, onCancel, onConfirm, waveformActive)
        }
    }
}

/**
 * One listening surface of the Ruta B chamber: shadow, outer
 * hairline, opaque bezel, then the sunken well — solid
 * [AuraBubbleTokens.WellSurface] with its confined radial glow —
 * and the carved bevel ring on the well's own outline, with the
 * caller's content over it all. The chain is [BubbleSurface]'s
 * (graphicsLayer shadow with clip off, border, background) and
 * installs no pointer-input node, so the pill's touch fall-through
 * holds exactly as it did under the glass. The well and its
 * bevel ring draw at [wellExponent], the seed's Lamé exponent
 * for the caller's seat (SEMILLA-BURBUJA §4.1: the resting
 * well at n = 3,6, the centre visor at n = 3,1).
 */
@Composable
private fun ChamberSurface(
    bezel: Color,
    well: Color,
    outerShape: Shape,
    wellRadius: Dp,
    wellExponent: Float,
    wellGlow: Boolean,
    border: List<Color> = AuraBubbleTokens.BorderOuter,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shadowPx = with(LocalDensity.current) { AuraBubbleTokens.Elevation.toPx() }
    Box(
        modifier
            .graphicsLayer {
                this.shadowElevation = shadowPx
                this.spotShadowColor = AuraBubbleTokens.SpotShadowColor
                this.ambientShadowColor = AuraBubbleTokens.AmbientShadowColor
                this.shape = outerShape
                clip = false
            }
            .border(
                BorderStroke(
                    AuraBubbleTokens.BorderWidth,
                    Brush.verticalGradient(border),
                ),
                outerShape,
            )
            .background(bezel, outerShape)
    ) {
        val wellShape = AuraSquircleShape(wellRadius, wellExponent)
        Box(
            Modifier
                .matchParentSize()
                .padding(AuraBubbleTokens.WellInset)
                .background(well, wellShape)
                .drawBehind {
                    if (wellGlow) {
                        // The micro-ambience, strictly confined to
                        // the well: the primary at 9 % in the centre,
                        // gone by 72 % of the well's short-side
                        // radius — drawn with an explicit radius so
                        // the falloff is the proposal's on any size.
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
                    }
                }
        )
        Box(
            Modifier
                .matchParentSize()
                .padding(AuraBubbleTokens.WellBevelInset)
                .border(
                    BorderStroke(
                        AuraBubbleTokens.BorderWidth,
                        Brush.verticalGradient(AuraBubbleTokens.BorderWellBevel),
                    ),
                    AuraSquircleShape(wellRadius - 0.5.dp, wellExponent),
                )
        )
        content()
    }
}

/** The resting brand square as a Ruta B chamber: the Aura mark
 * owns the well, in the primary the proposal gives it; state is
 * badges. While a delivery confirmation shows, the chamber wears
 * the confirm family (deep bezel, greened well) and the mark
 * gives way to the proposal's ringed check. */
@Composable
private fun RestingSquare(state: BubblePillState) {
    val confirm = state.deliveryConfirm
    val bezel = if (confirm) {
        AuraBubbleTokens.SurfaceConfirm
    } else {
        AuraBubbleTokens.BezelBase
    }
    ChamberSurface(
        bezel = bezel,
        well = if (confirm) {
            AuraBubbleTokens.WellConfirmSurface
        } else {
            AuraBubbleTokens.WellSurface
        },
        border = if (confirm) {
            AuraBubbleTokens.BorderConfirm
        } else {
            AuraBubbleTokens.BorderOuter
        },
        outerShape = AuraSquircleBubble,
        wellRadius = AuraBubbleTokens.RestingWellRadius,
        wellExponent = 3.6f,
        wellGlow = true,
        modifier = Modifier.size(56.dp),
    ) {
        if (confirm) {
            DeliveryCheckGlyph(Modifier.align(Alignment.Center))
        } else {
            Icon(
                // The bubble-weight cut of the brand asset: its
                // 2,86 stroke renders the seed's 3,1 dp at this
                // 26 dp seat (the base asset's 2,4 is the hero's
                // own calibrated weight — see the drawable).
                painter = painterResource(R.drawable.ic_aura_mark_bubble),
                contentDescription = null,
                tint = AuraBubbleTokens.BrandPrimary,
                modifier = Modifier
                    .size(26.dp)
                    .align(Alignment.Center),
            )
        }
        if (state.restingBadge) {
            // The bevel/badge clash the proposal measured, resolved
            // by mounting: the 10 dp error dot rides a 14 dp
            // knockout ring in the bezel's own colour, straddling
            // the top-end corner at the proposal's (-2, -2) offset.
            // The badge's centre sits 5 dp inside the corner, over
            // the corner pad where the bezel is diagonally deep —
            // the well's arc passes ≈11,7 dp from the corner along
            // the diagonal — and the ring, not the carved bevel, is
            // the line its edge interrupts, so the 4,5 dp side band
            // and the well's ring read continuous everywhere except
            // directly under the badge, where the bezel colour
            // itself takes over.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(2.dp, (-2).dp)
                    .size(14.dp)
                    .background(bezel, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(AuraBubbleTokens.ErrorDot, CircleShape)
                )
            }
        }
        if (state.pasteBadge) {
            // The 18 dp paste badge, mounted the same way at the
            // proposal's (-4, -4) offset: its deep-green fill is
            // ringed 1,5 dp in the bezel's colour, so where it
            // crosses the well's corner arc (≈5 dp along the
            // diagonal) the bezel line continues through its own
            // ring instead of breaking.
            BubbleSurface(
                shape = CircleShape,
                color = AuraBubbleTokens.PasteBadgeSurface,
                border = BorderStroke(1.5.dp, bezel),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset((-4).dp, (-4).dp)
                    .size(18.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_content_paste),
                        contentDescription = null,
                        tint = AuraBubbleTokens.ConfirmGlyph,
                        modifier = Modifier.size(9.dp),
                    )
                }
            }
        }
    }
}

/** The delivery confirmation's glyph, drawn to the proposal: a
 * 24 dp ring (1,6 dp, the primary at 38 %) around its check
 * (2,3 dp, round caps and joins) — the vector the resting square
 * used to swap in was the filled Material disc, whose solid face
 * is not this glyph. The check's path is the proposal's tile
 * check scaled from its 20 dp box to this 24 dp one. */
@Composable
private fun DeliveryCheckGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        drawCircle(
            color = AuraBubbleTokens.BrandPrimary.copy(alpha = 0.38f),
            radius = 9.6.dp.toPx(),
            style = Stroke(width = 1.6.dp.toPx()),
        )
        val check = Path().apply {
            moveTo(5.0.dp.toPx(), 12.5.dp.toPx())
            lineTo(9.7.dp.toPx(), 17.2.dp.toPx())
            lineTo(19.0.dp.toPx(), 7.4.dp.toPx())
        }
        drawPath(
            path = check,
            color = AuraBubbleTokens.ConfirmGlyph,
            style = Stroke(
                width = 2.3.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
    }
}

/** The active capsule row: [X] · centre chamber · [✓]/busy. */
@Composable
private fun ActiveCapsule(
    state: BubblePillState,
    level: Float,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    waveformActive: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(48.dp),
    ) {
        if (state.showsCancel) {
            ActionTile(
                background = AuraBubbleTokens.SurfaceCancel,
                border = BorderStroke(
                    AuraBubbleTokens.BorderWidth,
                    Brush.verticalGradient(AuraBubbleTokens.BorderCancel),
                ),
                onClick = onCancel,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = AuraBubbleTokens.CancelGlyph,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        ChamberSurface(
            bezel = AuraBubbleTokens.BezelBase,
            well = AuraBubbleTokens.WellSurface,
            outerShape = AuraSquircleCapsule,
            wellRadius = AuraBubbleTokens.CentreWellRadius,
            wellExponent = 3.1f,
            // While processing, the well carries no base glow:
            // the light there is the processing glow itself.
            wellGlow = state.glyph != OverlayPillPolicy.Glyph.BUSY,
            modifier = Modifier
                .width(AuraBubbleTokens.CentreWidth)
                .height(48.dp),
        ) {
            val wave = state.glyph == OverlayPillPolicy.Glyph.MIC ||
                state.glyph == OverlayPillPolicy.Glyph.BUSY
            if (wave) {
                if (state.glyph == OverlayPillPolicy.Glyph.BUSY) {
                    ChamberGlow(Modifier.align(Alignment.Center))
                }
                BubbleWaveform(
                    level = level,
                    dimmed = state.glyph == OverlayPillPolicy.Glyph.BUSY,
                    active = waveformActive,
                    barColor = AuraBubbleTokens.BrandPrimary,
                    barCount = AuraBubbleTokens.WaveBarCount,
                    barWidth = AuraBubbleTokens.WaveBarWidth,
                    barGap = AuraBubbleTokens.WaveBarGap,
                    minBarHeight = AuraBubbleTokens.WaveMinBarHeight,
                    maxBarHeight = AuraBubbleTokens.WaveMaxBarHeight,
                    modifier = Modifier
                        .size(
                            width = AuraBubbleTokens.WaveWidth,
                            height = AuraBubbleTokens.WaveHeight,
                        )
                        .align(Alignment.Center),
                )
            } else {
                Icon(
                    painter = painterResource(
                        when (state.glyph) {
                            OverlayPillPolicy.Glyph.PASTE -> R.drawable.ic_content_paste
                            OverlayPillPolicy.Glyph.WARNING -> R.drawable.ic_error
                            else -> R.drawable.ic_aura_mark
                        }
                    ),
                    contentDescription = null,
                    tint = if (state.glyph == OverlayPillPolicy.Glyph.WARNING) {
                        AuraBubbleTokens.ErrorDot
                    } else {
                        AuraBubbleTokens.CentreGlyph
                    },
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.Center),
                )
            }
        }
        if (state.rightCircle != OverlayPillPolicy.RightCircle.HIDDEN) {
            Spacer(Modifier.width(8.dp))
            val busy = state.rightCircle == OverlayPillPolicy.RightCircle.SPINNER
            ActionTile(
                background = if (busy) {
                    AuraBubbleTokens.SurfaceConfirmBusy
                } else {
                    AuraBubbleTokens.SurfaceConfirm
                },
                border = BorderStroke(
                    AuraBubbleTokens.BorderWidth,
                    Brush.verticalGradient(
                        if (busy) {
                            AuraBubbleTokens.BorderConfirmBusy
                        } else {
                            AuraBubbleTokens.BorderConfirm
                        }
                    ),
                ),
                onClick = onConfirm,
            ) {
                // The busy slot's paint is the proposal's dimmed
                // check on the busy tone — the glow that used to
                // live here moved into the centre visor, where the
                // proposal confines it (see ChamberGlow). The slot
                // itself, and the tap it still takes, are the
                // policy's, exactly as when its paint was a spinner
                // and then a glow.
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = stringResource(R.string.action_stop),
                    tint = if (busy) {
                        AuraBubbleTokens.ConfirmGlyphBusy
                    } else {
                        AuraBubbleTokens.ConfirmGlyph
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * The processing glow as the proposal confines it to the centre
 * visor: the secondary gathered into a solid 10 dp core, a 20 dp
 * halo at 30 % and a 34 dp halo of the primary at 14 % around it,
 * breathing on the proposal's 1 800 ms cycle. It paints BEHIND the
 * dimmed waveform — the wave stays the readout, the glow is its
 * light. With animations off the glow rests at full strength, the
 * waveform's own degradation rule.
 */
@Composable
private fun ChamberGlow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val animate = remember(context) { waveformAnimationsAllowed(context) }
    val pulse = if (animate) {
        val transition = rememberInfiniteTransition(label = "chamberGlow")
        val value by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "chamberGlowPulse",
        )
        value
    } else {
        1f
    }
    Box(modifier.size(34.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(34.dp)
                .alpha(0.14f * pulse)
                .background(AuraBubbleTokens.BrandPrimary, CircleShape)
        )
        Box(
            Modifier
                .size(20.dp)
                .alpha(0.30f * pulse)
                .background(AuraBubbleTokens.BrandSecondary, CircleShape)
        )
        Box(
            Modifier
                .size(10.dp)
                .background(AuraBubbleTokens.BrandSecondary, CircleShape)
        )
    }
}

/**
 * The processing slot's paint since the approved reference
 * (2026-12-24): no generic spinner — the wave's energy gathered
 * into a glowing core, a halo breathing around a solid centre.
 * The slot itself (and the tap it still takes) is the policy's;
 * only the paint changed. With animations off the glow rests at
 * full strength, the waveform's own degradation rule. Its one
 * remaining caller is the card's header; the pill's busy paint is
 * [ChamberGlow] since Ruta B.
 */
@Composable
internal fun ProcessingGlow(
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    boxSize: androidx.compose.ui.unit.Dp = 24.dp,
    coreSize: androidx.compose.ui.unit.Dp = 12.dp,
) {
    val context = LocalContext.current
    val animate = remember(context) { waveformAnimationsAllowed(context) }
    val pulse = if (animate) {
        val transition = rememberInfiniteTransition(label = "processingGlow")
        val value by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(700),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "processingGlowPulse",
        )
        value
    } else {
        1f
    }
    Box(modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(boxSize)
                .alpha(0.35f * pulse)
                .background(color, CircleShape)
        )
        Box(
            Modifier
                .size(coreSize)
                .alpha(0.65f + 0.35f * pulse)
                .background(color, CircleShape)
        )
    }
}

/** The M8 safety net's tile: the capsule's neutral-tile register
 * (48 dp, the family's flat cancel tone) carrying the copy glyph
 * in the secondary, sitting to the LEFT of the resting square for
 * the post-delivery window — Wispr Flow's gesture: the copy
 * affordance where the finger already is, next to the record
 * surface. Once the copy lands, the glyph becomes the check in
 * the primary colour (#A5D48B) for the rest of the window (§11.1),
 * and the square itself — mark, badges — is untouched; the tile
 * is gone when the window closes. Its tap is consumed by the same
 * `clickable` pattern as the capsule tiles, so the host view's
 * listener never sees it. */
@Composable
private fun CopyCircle(
    copied: Boolean,
    onClick: () -> Unit,
) {
    ActionTile(
        background = AuraBubbleTokens.SurfaceCopy,
        border = BorderStroke(
            AuraBubbleTokens.BorderWidth,
            Brush.verticalGradient(AuraBubbleTokens.BorderCopy),
        ),
        onClick = onClick,
    ) {
        if (copied) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = stringResource(R.string.a11y_copied_to_clipboard),
                tint = AuraBubbleTokens.BrandPrimary,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_content_copy),
                contentDescription = stringResource(R.string.floating_bubble_copy_last),
                tint = AuraBubbleTokens.BrandSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** One 48 dp action tile, a flat single plane of the Ruta B
 * family in the exact squircle at the seed's 24 dp quadrant
 * semi-axis (the AuraSquircleSmall span, capped at h/2,
 * n = 3,7; SEMILLA-BURBUJA §2) — the 14 dp this
 * seat used to pass was the token's equivalent radius mistaken
 * for the span, and the tiles rendered visibly squarer than the
 * capsule beside them (re-audit R-01b) — under the family's
 * tinted 12 dp shadow. `clickable` is the
 * Compose counterpart of today's clickable wrappers: the tap is
 * consumed here and never reaches the host view's touch listener,
 * as with the XML circles it replaces. The glyph box fills the
 * tile before it centres its content: without the fill it wraps
 * the glyph and the centring aligns a wrap-sized box in the
 * surface's top-start, so the ✕, the check and the copy glyph
 * painted small and stuck to the corner instead of centred
 * (the maintainer's measurement of 2026-12-27; the glyph sizes
 * themselves are the proposal's table and do not move). */
@Composable
private fun ActionTile(
    background: Color,
    border: BorderStroke,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    BubbleSurface(
        shape = AuraSquircleShape(24.dp, 3.7f),
        color = background,
        shadowElevation = AuraBubbleTokens.Elevation,
        spotColor = AuraBubbleTokens.SpotShadowColor,
        ambientColor = AuraBubbleTokens.AmbientShadowColor,
        border = border,
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/**
 * The live waveform: its shaping is ported — not approximated —
 * from the original `WaveformView` (removed in the escoba; this
 * port is now the only copy, and the original lives in git
 * history): same [WaveformEnvelope] targets, same one-pole
 * advance, same 0.4 s level timeout, same 50 ms idle cadence,
 * per-bar alpha from the envelope weight, and the same
 * degradation: with animations disabled or TalkBack's touch
 * exploration on, the envelope is drawn statically.
 *
 * Bar geometry is the caller's. By default it is the port's own
 * ([WaveformEnvelope.BAR_COUNT] bars; unit = w / (count +
 * (count − 1) · 0.65); min height 1.15 · bar width capped by
 * the envelope; max height 0.92 · h), which the card header's
 * miniature and the IME strip keep. The pill's centre visor
 * passes the seed's fixed geometry instead (SEMILLA-BURBUJA
 * §4.2: 11 bars of 3,0 dp, 4,0 dp gaps, heights 7–24 dp — the
 * wave tokens on [AuraBubbleTokens]); the envelope's targets
 * and weights are count-parameterised, so the shaping the
 * level drives is identical either way.
 */
@Composable
internal fun BubbleWaveform(
    level: Float,
    dimmed: Boolean,
    active: Boolean = true,
    recording: Boolean = true,
    modifier: Modifier = Modifier,
    barColor: Color? = null,
    barCount: Int = WaveformEnvelope.BAR_COUNT,
    barWidth: Dp? = null,
    barGap: Dp? = null,
    minBarHeight: Dp? = null,
    maxBarHeight: Dp? = null,
) {
    val context = LocalContext.current
    val animate = remember(context) { waveformAnimationsAllowed(context) }
    val barLevels = remember(barCount) { FloatArray(barCount) }
    val currentLevel by rememberUpdatedState(level)
    var frameTick by remember { mutableLongStateOf(0L) }

    if (animate && active) {
        LaunchedEffect(Unit) {
            var startedNanos = 0L
            var lastFrameNanos = 0L
            var lastLevelNanos = 0L
            var lastDrawNanos = 0L
            var seenLevel = 0f
            while (true) {
                withInfiniteAnimationFrameMillis { frameMs ->
                    val now = frameMs * 1_000_000L
                    if (startedNanos == 0L) startedNanos = now
                    if (currentLevel != seenLevel) {
                        seenLevel = currentLevel
                        lastLevelNanos = now
                    }
                    var dt = if (lastFrameNanos == 0L) 0f
                        else (now - lastFrameNanos) / 1_000_000_000f
                    if (dt > MAX_FRAME_SECONDS) dt = MAX_FRAME_SECONDS
                    lastFrameNanos = now
                    val effectiveLevel =
                        if ((now - lastLevelNanos) / 1_000_000_000f > LEVEL_TIMEOUT_SECONDS) 0f
                        else seenLevel
                    val timeSeconds = (now - startedNanos) / 1_000_000_000f
                    val idle = effectiveLevel <= 0f
                    // The original WaveformView re-armed its idle redraw at 50 ms, not
                    // per frame; keep that cadence (and its cost) here.
                    if (idle && lastDrawNanos != 0L &&
                        now - lastDrawNanos < IDLE_FRAME_NANOS
                    ) {
                        return@withInfiniteAnimationFrameMillis
                    }
                    lastDrawNanos = now
                    for (i in barLevels.indices) {
                        val target = if (idle) {
                            WaveformEnvelope.idleTarget(i, barLevels.size, timeSeconds)
                        } else {
                            WaveformEnvelope.target(effectiveLevel, i, barLevels.size, timeSeconds)
                        }
                        barLevels[i] = if (idle) target
                            else WaveformEnvelope.advance(barLevels[i], target, dt)
                    }
                    frameTick = now
                }
            }
        }
    } else {
        // Static envelope, as the original WaveformView drew it without animation:
        // bars sit on their targets and only a new level repaints.
        val timeSeconds = 0f
        for (i in barLevels.indices) {
            barLevels[i] = if (level <= 0f) {
                WaveformEnvelope.idleTarget(i, barLevels.size, timeSeconds)
            } else {
                WaveformEnvelope.target(level, i, barLevels.size, timeSeconds)
            }
        }
    }

    val paint = barColor ?: if (recording) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Canvas(modifier.alpha(if (dimmed) PROCESSING_ALPHA else 1f)) {
        // Reading frameTick is what subscribes this draw to the frame loop.
        @Suppress("UNUSED_EXPRESSION") frameTick
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val count = barLevels.size
        val unit = w / (count + (count - 1) * GAP_RATIO)
        val barWidthPx = barWidth?.toPx() ?: maxOf(1f, unit)
        val gapPx = barGap?.toPx() ?: barWidthPx * GAP_RATIO
        val radius = barWidthPx / 2f
        val rowWidth = count * barWidthPx + (count - 1) * gapPx
        val start = (w - rowWidth) / 2f
        val minHeight = minBarHeight?.toPx()
            ?: WaveformEnvelope.minBarHeight(barWidthPx, h)
        val maxHeight = maxBarHeight?.toPx() ?: h * MAX_BAR_HEIGHT_FRACTION
        val centerY = h / 2f
        for (i in 0 until count) {
            val amplitude = barLevels[i].coerceIn(0f, 1f)
            val height = minHeight + (maxHeight - minHeight) * amplitude
            val left = start + i * (barWidthPx + gapPx)
            val weight = WaveformEnvelope.weight(i, count)
            drawRoundRect(
                color = paint,
                topLeft = Offset(left, centerY - height / 2f),
                size = Size(barWidthPx, height),
                cornerRadius = CornerRadius(radius, radius),
                alpha = 1f - (1f - weight) * 70f / 255f,
            )
        }
    }
}

/** The original `WaveformView.animationsAllowed`, unchanged: system animators off
 * or TalkBack touch exploration on means a static envelope. */
internal fun waveformAnimationsAllowed(context: Context): Boolean {
    if (!ValueAnimator.areAnimatorsEnabled()) return false
    return try {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager?
        am == null || !am.isTouchExplorationEnabled
    } catch (t: Throwable) {
        true
    }
}

private const val GAP_RATIO = 0.65f
private const val MAX_BAR_HEIGHT_FRACTION = 0.92f
private const val LEVEL_TIMEOUT_SECONDS = 0.4f
private const val MAX_FRAME_SECONDS = 0.05f
private const val IDLE_FRAME_NANOS = 50_000_000L

/** Waveform alpha while the pill processes (the service's
 * BUBBLE_WAVEFORM_PROCESSING_ALPHA: the wave stays visible, faded,
 * next to the processing glow). */
private const val PROCESSING_ALPHA = 0.35f
