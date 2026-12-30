package com.marodriguezd.auratranscribe.ui.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleCapsule
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.theme.AuraTextFamily
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceDark
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceVariantDark
import com.marodriguezd.auratranscribe.ui.theme.SurfaceBrightDark

/**
 * The live-subtitle caption surface as a composable — the retired
 * `res/layout/service_subtitle.xml` tree restated one-to-one,
 * wearing the Verdigrís Acústico strip (§3.10) since wave 5:
 *
 * - outer frame: 12 dp padding around the strip (the layout's root);
 * - strip: the house surface ([AuraSurface], the floating tier)
 *   in the seat's own invariant material — the caption overlay
 *   background #182024 at full opacity (the token the language
 *   carries since wave 1 for exactly this seat), on the capsule
 *   squircle (§2.3: the subtitle strip's own row of the scale),
 *   with §3.10's hairline (the pale green at 22 % falling to the
 *   mint at 10 %) and its 12 dp dual shadow — spanning the
 *   caption's full width, with a horizontal row inside, 12 dp
 *   padding, vertically centred. Until wave 5 the strip resolved
 *   through the pushed scheme like the surfaces around it; the
 *   design's seat is invariant (it floats over arbitrary video,
 *   like the bubble floats over other apps), and the scheme no
 *   longer paints any part of it;
 * - caption text: weight 1, Inter Medium at 18 sp in the
 *   invariant soft white #EDF4EE (§2.7 measures it at 14.77:1
 *   over the strip) — the XML-era black shadow the text carried
 *   for legibility is retired with the invariant: over a known
 *   opaque ground it is no longer needed;
 * - the partial tail (the snapshot's span from
 *   [SubtitleCaptionState.partialTailStart] to the end) paints in
 *   the house mint #85D7AE (9.70:1, §2.7): the colour register —
 *   the words still being recognised read as a different colour,
 *   not a fainter one;
 * - close affordance: the same `ic_close` glyph in a 48 dp
 *   target (`@dimen/min_touch_target`), now on its subtle tile
 *   (#273136, §3.10) with the glyph in the muted #A8B8B2,
 *   described by `@string/action_close`; tapping it runs
 *   [onClose], which in the service sends itself `ACTION_STOP` —
 *   the same intent the XML button's listener sent.
 *
 * The surface paints the [SubtitleCaptionState] snapshot and
 * nothing else: no windowing, no stabilization, no measurement
 * lives here. The surface chain carries **no pointer-input
 * node**, so the window's touch story is exactly the one it has
 * always had: the close button consumes its own taps and
 * everything else reaches the service's root-view drag listener
 * (see `SubtitleCaptionAdapter`).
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
        AuraSurface(
            modifier = Modifier.fillMaxWidth(),
            tier = AuraSurfaceTier.MonolithFloating,
            shape = AuraSquircleCapsule,
            containerColor = AuraDesignTokens.Acoustic.CaptionOverlayBg,
            borderBrush = Brush.verticalGradient(
                listOf(Color(0x38D8EFE2), Color(0x1A85D7AE)),
            ),
            shadowElevation = 12.dp,
        ) {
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
                        color = OnSurfaceDark,
                        fontFamily = AuraTextFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 18.sp,
                    ),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .background(SurfaceBrightDark, AuraSquircleSmall),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_close),
                        tint = OnSurfaceVariantDark,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

/** The visible text with its partial tail in the house mint, when
 * the snapshot carries one in range; the plain string otherwise.
 * The tail is the pipeline's own partial flag made visible — the
 * span the snapshot names, in the invariant mint (§2.7). */
@Composable
private fun captionText(state: SubtitleCaptionState): androidx.compose.ui.text.AnnotatedString {
    val tailStart = state.partialTailStart
    if (tailStart < 0 || tailStart >= state.text.length) {
        return androidx.compose.ui.text.AnnotatedString(state.text)
    }
    val mint = AuraDesignTokens.Acoustic.ProcessingGlow
    return buildAnnotatedString {
        append(state.text.substring(0, tailStart))
        withStyle(SpanStyle(color = mint)) {
            append(state.text.substring(tailStart))
        }
    }
}
