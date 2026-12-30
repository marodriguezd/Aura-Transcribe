package com.marodriguezd.auratranscribe.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import kotlin.math.min

/**
 * The Insights activity chart (§3.13): one bar per day for the
 * last [com.marodriguezd.auratranscribe.InsightsStats.ACTIVITY_DAYS]
 * days, oldest first, height proportional to the words dictated
 * that day — the classic view's geometry carried over measure
 * for measure (slot per day, bar at 62 % of the slot centred in
 * it, a day with no dictation as a short stub on the baseline so
 * the time axis stays readable), with the seat's two changes:
 * the bars' top ends round at 4 dp (§3.13, where the classic
 * capsule rounded every corner), and the peak day's bar carries
 * the `secondary` halo — its own silhouette widened 3 dp on the
 * sides and the top, painted behind it in the mint at a third
 * strength (the accent the wave-2 bridge left unseated, closed
 * here). Bars paint in `primary`, stubs and the baseline in
 * `surfaceContainerHighest`; no wallpaper colour reaches the
 * chart. The composable carries the same spoken description the
 * classic view carried.
 */
@Composable
fun InsightsChart(
    wordsPerDay: IntArray,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val stubColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val peakColor = MaterialTheme.colorScheme.secondary
    val description = stringResource(R.string.insights_chart_description)
    Canvas(
        modifier = modifier.semantics { contentDescription = description },
    ) {
        val count = wordsPerDay.size
        if (count == 0) return@Canvas
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        var max = 0
        for (value in wordsPerDay) max = maxOf(max, value)
        val peakIndex = if (max > 0) wordsPerDay.indexOf(max) else -1

        val slot = width / count
        val barWidth = maxOf(2.dp.toPx(), slot * 0.62f)
        val inset = (slot - barWidth) / 2f
        val bottom = height
        val stubHeight = maxOf(2.dp.toPx(), height * 0.03f)
        val topRadius = 4.dp.toPx()
        val haloGrow = 3.dp.toPx()

        fun barPath(left: Float, barHeight: Float, grow: Float): Path {
            val radius = min(
                topRadius + grow,
                min((barWidth + 2f * grow) / 2f, (barHeight + grow) / 2f),
            )
            return Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(
                            left = left - grow,
                            top = bottom - barHeight - grow,
                            right = left + barWidth + grow,
                            bottom = bottom,
                        ),
                        topLeft = CornerRadius(radius, radius),
                        topRight = CornerRadius(radius, radius),
                        bottomRight = CornerRadius.Zero,
                        bottomLeft = CornerRadius.Zero,
                    )
                )
            }
        }

        // Baseline the bars sit on: the classic rounded line
        // centred on the bottom edge.
        drawRoundRect(
            color = stubColor,
            topLeft = Offset(0f, bottom - stubHeight / 2f),
            size = Size(width, stubHeight),
            cornerRadius = CornerRadius(stubHeight / 2f, stubHeight / 2f),
        )

        for (i in 0 until count) {
            val left = i * slot + inset
            val value = wordsPerDay[i]
            val barHeight = if (max > 0 && value > 0) {
                maxOf(stubHeight * 2f, height * (value / max.toFloat()))
            } else {
                stubHeight
            }
            if (i == peakIndex) {
                drawPath(
                    path = barPath(left, barHeight, haloGrow),
                    color = peakColor,
                    alpha = 0.35f,
                )
            }
            drawPath(
                path = barPath(left, barHeight, 0f),
                color = if (value > 0) barColor else stubColor,
            )
        }
    }
}
