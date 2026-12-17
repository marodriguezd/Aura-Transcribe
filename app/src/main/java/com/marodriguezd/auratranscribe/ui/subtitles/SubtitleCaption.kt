package com.marodriguezd.auratranscribe.ui.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.R

/**
 * The live-subtitle caption surface as a composable — the retired
 * `res/layout/service_subtitle.xml` tree restated one-to-one:
 *
 * - outer frame: 12 dp padding around the card (the layout's root);
 * - card: horizontal row, 12 dp padding, vertically centred, on the
 *   documented overlay scrim (`@color/subs_scrim`, #CC000000) with the
 *   `bg_card` corner (M3 medium, 12 dp);
 * - caption text: weight 1, 18 sp, `@color/subs_scrim_fg` (white) with
 *   the XML's 1/1/2 black shadow;
 * - close affordance: the same `ic_close` glyph in a 48 dp target
 *   (`@dimen/min_touch_target`) with 12 dp inner padding, described by
 *   `@string/action_close`; tapping it runs [onClose], which in the
 *   service sends itself `ACTION_STOP` — the same intent the XML
 *   button's listener sent.
 *
 * The surface paints the [SubtitleCaptionState] snapshot and nothing
 * else: no windowing, no stabilization, no measurement lives here.
 * The partial tail is the snapshot's span from
 * [SubtitleCaptionState.partialTailStart] to the end, coloured with
 * the base colour at the `withPartialAlpha` factor (191/255 of the
 * alpha — for the opaque scrim foreground, an alpha of 191/255),
 * exactly the `ForegroundColorSpan` the service built before.
 *
 * The text's laid-out width in px is reported through
 * [onTextWidthChanged]: the service's overflow-cut measurer must be
 * fed the composition's real text width (the old code read
 * `TextView.getWidth()` minus padding), and this is the only place
 * that width exists.
 *
 * Dragging is **not** here: the service's root-view touch listener
 * operates on the window params, not on the content, and attaches to
 * the host's `ComposeView` unchanged (see `SubtitleCaptionAdapter`).
 */
@Composable
fun SubtitleCaption(
    state: SubtitleCaptionState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onTextWidthChanged: (Int) -> Unit = {},
) {
    Box(modifier = modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScrimColor, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = captionText(state),
                modifier = Modifier
                    .weight(1f)
                    .onSizeChanged { onTextWidthChanged(it.width) },
                style = TextStyle(
                    color = ScrimForeground,
                    fontSize = 18.sp,
                    shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 2f),
                ),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_close),
                    tint = ScrimForeground,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

/** The visible text with its partial tail dimmed, when the snapshot
 * carries one in range; the plain string otherwise. */
private fun captionText(state: SubtitleCaptionState): androidx.compose.ui.text.AnnotatedString {
    val tailStart = state.partialTailStart
    if (tailStart < 0 || tailStart >= state.text.length) {
        return androidx.compose.ui.text.AnnotatedString(state.text)
    }
    return buildAnnotatedString {
        append(state.text.substring(0, tailStart))
        withStyle(SpanStyle(color = ScrimForeground.copy(alpha = PARTIAL_ALPHA))) {
            append(state.text.substring(tailStart))
        }
    }
}

/** `@color/subs_scrim` — the documented overlay scrim (AGENTS.md §12). */
private val ScrimColor = Color(0xCC000000)

/** `@color/subs_scrim_fg`. */
private val ScrimForeground = Color(0xFFFFFFFF)

/** The `SubtitleDisplayStabilizer.withPartialAlpha` factor: 191/255. */
private const val PARTIAL_ALPHA = 191f / 255f
