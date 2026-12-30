package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBlock
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

/**
 * The selected block of the floating glass bar, aligned with
 * Project Mountain's bar as measured on its real captures
 * (2026-12-19, `nav-bar-align` pass): a wide rounded block in the
 * dark-green `primaryContainer` (#295017 on the dark scheme)
 * carrying the destination's icon over its label in
 * `onPrimaryContainer` (#C0F0A5), the block vertically centred in
 * the bar. The width fills the destination's slot at Mountain's
 * measured proportion: re-measured on the closing captures in
 * the visual correction pass (VC-5, 2026-12-19), Mountain's
 * block spans 72.4 dp of its 79.5 dp destination pitch — the
 * pitch minus ≈7 dp, a ≈91 % fill — so the rule is the
 * proportion, not the absolute width: this block takes the
 * whole slot the bar's shell hands it (the pitch minus the
 * shell's own 8 dp of column padding, the same ≈91 % fill at
 * Aura's wider four-destination pitch). The absolute 72 dp cap
 * of the similarity pass (SIM-3) is superseded by Miguel's bar
 * specification of 2026-12-19 15:00 — a squircle block that
 * fills its segment, icon and label inside — and his earlier
 * "tight" reading of the filled block is answered by Mountain's
 * own proportion, which is this fill. The height is fixed at
 * 56 dp (Mountain's measures 56.8) and the corner is the house
 * squircle at 20 dp ([AuraSquircleBlock]) — Miguel's standing
 * note: the selected marker is an exact squircle, never a
 * stadium pill.
 *
 * The geometry is fixed whether or not the destination is
 * selected — an unselected slot is the same block painted
 * transparent, its content in the caller's unselected register —
 * so selection changes never move a neighbour, and the swap is a
 * cut, not an animation: per DV-4 the chrome does not move; only
 * the voice signal does. The bar itself decides placement; this
 * component is only the block.
 *
 * Since wave 3 the selected block also wears the hairline
 * §3.1 fixes for it: the affirmative border of §2.2 — the
 * gradient on the dark scheme, the primary-ink gradient on the
 * light scheme's pale fill — drawn inside the same squircle, so
 * the selected destination reads by edge as well as by fill.
 */
@Composable
fun AuraSelectedIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    content: @Composable () -> Unit,
) {
    val selectedBorder = if (LocalAuraDarkTheme.current) {
        Brush.verticalGradient(AuraDesignTokens.Affirmative.Border)
    } else {
        Brush.verticalGradient(AuraDesignTokens.Affirmative.BorderLight)
    }
    CompositionLocalProvider(
        LocalContentColor provides if (selected) contentColor else LocalContentColor.current
    ) {
        Box(
            modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(
                    color = if (selected) containerColor else Color.Transparent,
                    shape = AuraSquircleBlock,
                )
                .then(
                    if (selected) {
                        Modifier.border(
                            BorderStroke(1.dp, selectedBorder),
                            AuraSquircleBlock,
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
