package com.marodriguezd.auratranscribe.ui.subtitles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier

/**
 * The live-subtitle caption surface as a composable — the retired
 * `res/layout/service_subtitle.xml` tree restated one-to-one, wearing
 * the visual phase's decided strip (DV-6.9 · T1 «Cinta de cristal»):
 *
 * - outer frame: 12 dp padding around the strip (the layout's root);
 * - strip: the house surface ([AuraSurface], the floating tier) in
 *   place of the old `@color/subs_scrim` card and of the tinted glass
 *   (Receta 2) it wore until wave 1 of the Verdigrís Acústico
 *   language — the strip's own invariant caption material (#182024,
 *   §3.10) is wave 5's — spanning the caption's full width, with a
 *   horizontal row inside, 12 dp padding, vertically centred;
 * - caption text: weight 1, 18 sp in the house type (the theme's
 *   platform family, as everywhere in the app) in the scheme's
 *   `onSurface` — the board's soft white on the dark glass, the
 *   derived dark on the light one — with the XML's 1/1/2 black
 *   shadow kept as the legibility device over moving video;
 * - the partial tail (the snapshot's span from
 *   [SubtitleCaptionState.partialTailStart] to the end) paints in
 *   the house mint, the scheme's `secondary` (#85D7AE on dark):
 *   DV-6.9 replaces the View era's dimming (the tail at 191/255 of
 *   the base alpha) with the colour register — the words still
 *   being recognised read as a different colour, not a fainter one;
 * - close affordance: the same `ic_close` glyph in a 48 dp target
 *   (`@dimen/min_touch_target`) with 12 dp inner padding, described
 *   by `@string/action_close`; tapping it runs [onClose], which in
 *   the service sends itself `ACTION_STOP` — the same intent the
 *   XML button's listener sent.
 *
 * The surface paints the [SubtitleCaptionState] snapshot and
 * nothing else: no windowing, no stabilization, no measurement
 * lives here. The surface paints through `BubbleSurface`'s chain and
 * carries **no pointer-input node**, so the window's touch story is
 * exactly the one it has always had: the close button consumes its
 * own taps and everything else reaches the service's root-view
 * drag listener (see `SubtitleCaptionAdapter`).
 *
 * The text's laid-out width in px is reported through
 * [onTextWidthChanged]: the service's overflow-cut measurer must be
 * fed the composition's real text width (the old code read
 * `TextView.getWidth()` minus padding), and this is the only place
 * that width exists.
 *
 * Dragging is **not** here: the service's root-view touch listener
 * operates on the window params, not on the content, and attaches
 * to the host's `ComposeView` unchanged (see
 * `SubtitleCaptionAdapter`).
 */
@Composable
fun SubtitleCaption(
    state: SubtitleCaptionState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onTextWidthChanged: (Int) -> Unit = {},
) {
    Box(modifier = modifier.fillMaxWidth().padding(12.dp)) {
        AuraSurface(modifier = Modifier.fillMaxWidth(), tier = AuraSurfaceTier.MonolithFloating) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = captionText(state),
                    modifier = Modifier
                        .weight(1f)
                        .onSizeChanged { onTextWidthChanged(it.width) },
                    style = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 2f),
                    ),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

/** The visible text with its partial tail in the house mint, when
 * the snapshot carries one in range; the plain string otherwise.
 * The tail is the pipeline's own partial flag made visible — the
 * span the snapshot names, in the scheme's `secondary`. */
@Composable
private fun captionText(state: SubtitleCaptionState): androidx.compose.ui.text.AnnotatedString {
    val tailStart = state.partialTailStart
    if (tailStart < 0 || tailStart >= state.text.length) {
        return androidx.compose.ui.text.AnnotatedString(state.text)
    }
    val mint = MaterialTheme.colorScheme.secondary
    return buildAnnotatedString {
        append(state.text.substring(0, tailStart))
        withStyle(SpanStyle(color = mint)) {
            append(state.text.substring(tailStart))
        }
    }
}
