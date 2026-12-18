package com.marodriguezd.auratranscribe.ui.models

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.components.AuraProgressRing

/**
 * The ring of a model card (DV-6.6 · P1): the shared
 * [AuraProgressRing] with the card's size as a number at its
 * centre. The badge is where the piece's written rule is made
 * visible — **the arc shows state/progress; the size is always a
 * number** — so the centre text is not a parameter the caller can
 * forget: it is [ModelCardPresentation.centerLabel], the size
 * label, rendered in every state. The arc's colour follows the
 * state (the house mint for what is here, the primary green for
 * what is active or moving, a quiet variant for what is not here
 * yet); [arcColor] overrides it for the one caller that knows more
 * (the installed rows, whose active card is the primary one).
 */
@Composable
fun ModelRingBadge(
    presentation: ModelCardPresentation,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    arcColor: Color? = null,
) {
    val stateArc = when (presentation.state) {
        ModelCardState.INSTALLED -> MaterialTheme.colorScheme.primary
        ModelCardState.DOWNLOADING -> MaterialTheme.colorScheme.primary
        ModelCardState.PARTIAL -> MaterialTheme.colorScheme.secondary
        ModelCardState.VERIFYING -> MaterialTheme.colorScheme.secondary
        ModelCardState.AVAILABLE -> MaterialTheme.colorScheme.onSurfaceVariant
        ModelCardState.FAILED -> MaterialTheme.colorScheme.error
    }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        AuraProgressRing(
            fraction = presentation.arcFraction(),
            size = size,
            arcColor = arcColor ?: stateArc,
        )
        Text(
            text = presentation.centerLabel(),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}
