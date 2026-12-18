package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall

/**
 * The selected indicator of the floating glass bar: an exact
 * squircle (Miguel's standing note — the selected marker of the
 * house bars is a squircle, never a stadium pill) in the house
 * primary with the glyph on it in `onPrimary`, as the boards
 * render it (`dv1-a`, `dv3-3`: the lit green squircle behind the
 * selected destination's icon).
 *
 * The geometry is fixed whether or not the destination is
 * selected — an unselected slot is the same 64×32 box painted
 * transparent — so selection changes never move a neighbour, and
 * the swap is a cut, not an animation: per DV-4 the chrome does
 * not move; only the voice signal does. The bar itself (V1's
 * pass) decides placement and labels; this component is only the
 * marker, sized to the Material3 indicator's footprint so it can
 * also serve inside a stock `NavigationBarItem` if a surface
 * keeps one.
 */
@Composable
fun AuraSelectedIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalContentColor provides if (selected) contentColor else LocalContentColor.current
    ) {
        Box(
            modifier
                .size(width = 64.dp, height = 32.dp)
                .background(
                    color = if (selected) containerColor else Color.Transparent,
                    shape = AuraSquircleSmall,
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
