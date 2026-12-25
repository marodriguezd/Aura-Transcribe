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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.OverlayPillPolicy
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.WaveformEnvelope
import com.marodriguezd.auratranscribe.ui.components.AuraGlassSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleShape
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall

/**
 * The floating bubble's pill as a pure composable.
 *
 * Renders exactly the two surfaces `FloatingOverlayService` painted
 * in the View era from `overlay_floating_dictation.xml`:
 *
 *  - the resting square (56 dp, 16 dp corners, the Aura mark at 26 dp,
 *    corner badges for a waiting transcript and a missing accessibility
 *    service) — plus, only while the M8 copy window runs, the copy
 *    action tile at its left, in the capsule tiles' register, and
 *  - the active three-piece capsule ([X] tile · centre pill · [✓] /
 *    processing-glow tile, 48 dp pieces, 8 dp gaps, 8 dp shadow margin
 *    around the row — the window keeps the margin so the 6 dp
 *    elevation shadows are not clipped, exactly as the XML root's
 *    padding does). The pieces were circles in the XML era; the
 *    approved visual reference (2026-12-24) puts every touchable in
 *    the exact squircle, so the tiles wear [AuraSquircleSmall], and
 *    its processing state carries no generic spinner: the busy
 *    slot's paint is the pulsing glow ([ProcessingGlow]) while the
 *    policy still decides the slot itself. The reference's timer
 *    inside the centre pill stays out — this surface paints no
 *    text, by the parity rule below and §11.1.
 *
 * Parity notes, by construction:
 *
 *  - NO transcript text: the only strings are the content descriptions
 *    (the same four `floating_bubble_*` resources
 *    `updatePillDescription` picks between, chosen by the same
 *    glyph/announcement pair). No `Text` composable exists here.
 *  - NO gesture handling on the pill body: drag, tap and
 *    hold-to-talk stay in the service's `PillTouchListener`, attached
 *    to the host view exactly as it is attached to today's root view —
 *    it drives the window params, not the painted content. The only
 *    pointer consumers inside the composition are the two action
 *    tiles' `clickable`, mirroring today's clickable circle wrappers
 *    (they consume their own taps; the root listener never sees them).
 *    That fall-through only holds because the painted surfaces are
 *    [AuraGlassSurface] (the furniture) and [BubbleSurface] (the
 *    badges and the action circles), never Material3 `Surface`: a
 *    `Surface` installs a pointer-input node over its whole area,
 *    the host view then claims every touch as
 *    dispatched-to-composition, and the root listener starves
 *    (the 1.3.0 tap failure — see [BubbleSurface]). The glass paints
 *    with `BubbleSurface`'s exact chain, so the swap changes the
 *    material and nothing about dispatch.
 *  - The waveform is the REAL one: [BubbleWaveform] runs the same
 *    [WaveformEnvelope] math, frame rules and bar geometry as
 *    the original `WaveformView.onDraw` (the View-era original,
 *    removed in the escoba — its last version lives in git
 *    history), fed by the same level values.
 *
 * Colours come from [MaterialTheme] (the Verdigrís scheme) where the
 * XML drawables resolved `?attr/colorSurfaceInverse` /
 * `?attr/colorOnSurfaceInverse` / `?attr/colorPrimary` against the
 * service's themed context. Since V5 (B1 · Cápsula de cristal) the
 * two furniture surfaces — the resting square and the capsule's
 * centre pill — wear the visual phase's tinted glass instead of
 * the inverse surface: the glass tint (`surfaceContainerLow`) at
 * the recipe's standard strength, its content read as `onSurface`;
 * the waveform and the badges keep their roles (primary / error),
 * and the action circles keep theirs (surfaceVariant / primary).
 * Geometry, glyph precedence and badge logic are §11.1's and do
 * not move: the glass is the same material in the same two sizes
 * the pill already had.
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

/** The resting brand square: the Aura mark owns it, in the
 * primary voice the approved reference (2026-12-24) gives it;
 * state is badges. */
@Composable
private fun RestingSquare(state: BubblePillState) {
    AuraGlassSurface(
        shape = AuraSquircleSmall,
        shadowElevation = 6.dp,
        modifier = Modifier.size(56.dp),
    ) {
        Box(Modifier.size(56.dp)) {
            Icon(
                painter = painterResource(
                    if (state.deliveryConfirm) R.drawable.ic_check_circle else R.drawable.ic_aura_mark
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(26.dp)
                    .align(Alignment.Center),
            )
            if (state.restingBadge) {
                // 10 dp error dot, 6 dp from the top-end corner.
                BubbleSurface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(top = 6.dp, end = 6.dp)
                        .size(10.dp)
                        .align(Alignment.TopEnd),
                ) {}
            }
            if (state.pasteBadge) {
                // 18 dp paste badge, 4 dp from the top-start corner.
                BubbleSurface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 4.dp, start = 4.dp)
                        .size(18.dp)
                        .align(Alignment.TopStart),
                ) {
                    Box {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_paste),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.Center),
                        )
                    }
                }
            }
        }
    }
}

/** The active capsule row: [X] · centre pill · [✓]/glow. */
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
                background = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = onCancel,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        AuraGlassSurface(
            shape = AuraSquircleShape(24.dp),
            shadowElevation = 6.dp,
            modifier = Modifier.height(48.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp),
            ) {
                val wave = state.glyph == OverlayPillPolicy.Glyph.MIC ||
                    state.glyph == OverlayPillPolicy.Glyph.BUSY
                if (wave) {
                    BubbleWaveform(
                        level = level,
                        dimmed = state.glyph == OverlayPillPolicy.Glyph.BUSY,
                        active = waveformActive,
                        modifier = Modifier.size(width = 56.dp, height = 24.dp),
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
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (state.rightCircle != OverlayPillPolicy.RightCircle.HIDDEN) {
            Spacer(Modifier.width(8.dp))
            ActionTile(
                background = MaterialTheme.colorScheme.primary,
                onClick = onConfirm,
            ) {
                if (state.rightCircle == OverlayPillPolicy.RightCircle.SPINNER) {
                    ProcessingGlow(color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = stringResource(R.string.action_stop),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/**
 * The processing slot's paint since the approved reference
 * (2026-12-24): no generic spinner — the wave's energy gathered
 * into a glowing core, a halo breathing around a solid centre.
 * The slot itself (and the tap it still takes) is the policy's;
 * only the paint changed. With animations off the glow rests at
 * full strength, the waveform's own degradation rule.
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
 * (48 dp, surfaceVariant) carrying the copy glyph in the resting
 * glyphs' tint, sitting to the LEFT of the resting square for the
 * post-delivery window — Wispr Flow's gesture: the copy affordance
 * where the finger already is, next to the record surface. Once the
 * copy lands, the glyph becomes the check in the primary colour
 * (#A5D48B) for the rest of the window; the square itself — mark,
 * badges — is untouched, and the tile is gone when the window
 * closes. Its tap is consumed by the same `clickable` pattern as the
 * capsule tiles, so the host view's listener never sees it. */
@Composable
private fun CopyCircle(
    copied: Boolean,
    onClick: () -> Unit,
) {
    ActionTile(
        background = MaterialTheme.colorScheme.surfaceVariant,
        onClick = onClick,
    ) {
        if (copied) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = stringResource(R.string.a11y_copied_to_clipboard),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_content_copy),
                contentDescription = stringResource(R.string.floating_bubble_copy_last),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** One 48 dp action tile, in the exact squircle the approved
 * reference (2026-12-24) gives every touchable. `clickable` is the
 * Compose counterpart of today's clickable wrappers: the tap is
 * consumed here and never reaches the host view's touch listener,
 * as with the XML circles it replaces. */
@Composable
private fun ActionTile(
    background: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    BubbleSurface(
        shape = AuraSquircleSmall,
        color = background,
        shadowElevation = 6.dp,
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/**
 * The live waveform, ported — not approximated — from the original
 * `WaveformView` (removed in the escoba; this port is now the only
 * copy, and the original lives in git history):
 * same [WaveformEnvelope] targets, same one-pole advance, same 0.4 s
 * level timeout, same 50 ms idle cadence, same bar geometry
 * (unit = w / (count + (count − 1) · 0.65), min height 1.15 · bar
 * width, max height 0.92 · h, per-bar alpha from the envelope weight),
 * and the same degradation: with animations disabled or TalkBack's
 * touch exploration on, the envelope is drawn statically.
 */
@Composable
internal fun BubbleWaveform(
    level: Float,
    dimmed: Boolean,
    active: Boolean = true,
    recording: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val animate = remember(context) { waveformAnimationsAllowed(context) }
    val barLevels = remember { FloatArray(WaveformEnvelope.BAR_COUNT) }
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

    val barColor = if (recording) {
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
        val barWidth = maxOf(1f, unit)
        val gap = barWidth * GAP_RATIO
        val radius = barWidth / 2f
        val rowWidth = count * barWidth + (count - 1) * gap
        val start = (w - rowWidth) / 2f
        val minHeight = WaveformEnvelope.minBarHeight(barWidth, h)
        val maxHeight = h * MAX_BAR_HEIGHT_FRACTION
        val centerY = h / 2f
        for (i in 0 until count) {
            val amplitude = barLevels[i].coerceIn(0f, 1f)
            val height = minHeight + (maxHeight - minHeight) * amplitude
            val left = start + i * (barWidth + gap)
            val weight = WaveformEnvelope.weight(i, count)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, centerY - height / 2f),
                size = Size(barWidth, height),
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
