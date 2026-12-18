package com.marodriguezd.auratranscribe.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one progress ring of the visual phase (DV-6.6 · P1): a track
 * circle and, over it, an arc starting at the top. The component is
 * deliberately dumb about meaning — the caller owns the fraction,
 * and the fraction it is handed is a state/progress reading in
 * 0..1 (see `ModelRingPolicy`, which computes every fraction the
 * Models surface shows and takes no size input at all). A null
 * [fraction] paints the track alone: the state has no honest
 * fraction (an indeterminate download, the verification pass) and
 * the ring must not invent one.
 *
 * There is no motion in this component, by the DV-4 grammar («la
 * voz mueve»): the arc changes only when the caller's reading
 * changes — a live download's percent stepping — never through a
 * transition the component runs itself.
 */
@Composable
fun AuraProgressRing(
    fraction: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    strokeWidth: Dp = 5.dp,
    arcColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
) {
    Canvas(modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        val topLeft = Offset(inset, inset)
        drawCircle(
            color = trackColor,
            radius = (this.size.minDimension - strokePx) / 2f,
            center = center,
            style = Stroke(width = strokePx),
        )
        if (fraction != null && fraction > 0f) {
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = 360f * fraction.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}
