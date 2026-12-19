package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBlock

/**
 * The selected block of the floating glass bar, aligned with
 * Project Mountain's bar as measured on its real captures
 * (2026-12-19, `nav-bar-align` pass): a wide rounded block in the
 * dark-green `primaryContainer` (#295017 on the dark scheme)
 * carrying the destination's icon over its label in
 * `onPrimaryContainer` (#C0F0A5), the block vertically centred in
 * the bar. Mountain's block measures ≈72×57 dp with a ≈21 dp
 * corner; the width here is capped at Mountain's measured 72 dp
 * and centred in the host's slot (similarity pass SIM-3,
 * 2026-12-19: the block previously filled the slot — 85 dp on
 * the A059 — and read tight against it, where Mountain's leaves
 * glass breathing on both sides), the height is fixed at 56 dp
 * and the corner is the house squircle at 20 dp
 * ([AuraSquircleBlock]) — Miguel's standing note: the selected
 * marker is an exact squircle, never a stadium pill.
 *
 * The geometry is fixed whether or not the destination is
 * selected — an unselected slot is the same block painted
 * transparent, its content in the caller's unselected register —
 * so selection changes never move a neighbour, and the swap is a
 * cut, not an animation: per DV-4 the chrome does not move; only
 * the voice signal does. The bar itself decides placement; this
 * component is only the block.
 */
@Composable
fun AuraSelectedIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalContentColor provides if (selected) contentColor else LocalContentColor.current
    ) {
        Box(
            modifier
                .widthIn(max = 72.dp)
                .fillMaxWidth()
                .height(56.dp)
                .background(
                    color = if (selected) containerColor else Color.Transparent,
                    shape = AuraSquircleBlock,
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
