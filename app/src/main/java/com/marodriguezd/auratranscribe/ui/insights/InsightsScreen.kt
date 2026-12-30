package com.marodriguezd.auratranscribe.ui.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.InsightsStats
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import java.text.NumberFormat

/**
 * The Insights screen (§3.13, Fase B): the classic layout's
 * structure on the kit — the toolbar seat as the Models screen's
 * transparent app bar (Syne headline title, close tile), the
 * subtitle in the quiet register, and the three cards as
 * MonolithFlow monoliths at the Large span (metrics, activity
 * chart, per-surface totals), spaced and padded as the classic
 * cards were. The data is [InsightsStats] exactly as the classic
 * binding read it: the same rows, the same conditions (the
 * speaking-rate row only with real durations behind it, the
 * surfaces card only when entries name their surface), the same
 * integer formatting. While the history loads — a near-instant
 * file read — the screen shows the subtitle alone, as the
 * classic screen showed its unbound views.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    stats: InsightsStats?,
    historyEmpty: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.insights_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = dimensionResource(R.dimen.content_horizontal_margin),
                )
                .padding(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.insights_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (historyEmpty) {
                Text(
                    text = stringResource(R.string.insights_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (stats != null) {
                InsightsMetricsCard(stats)
                InsightsActivityCard(stats)
                val surfaces = remember(stats) { stats.surfaceTotals() }
                if (surfaces.isNotEmpty()) {
                    InsightsSurfacesCard(surfaces)
                }
                Spacer(modifier = Modifier.height(0.dp))
            }
        }
    }
}

@Composable
private fun InsightsMetricsCard(stats: InsightsStats) {
    val numbers = remember { NumberFormat.getIntegerInstance() }
    AuraSurface(
        tier = AuraSurfaceTier.MonolithFlow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = numbers.format(stats.totalWords),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.insights_label_total_words),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
            )
            InsightsStatRow(
                label = stringResource(R.string.insights_label_total_dictations),
                value = numbers.format(stats.totalDictations.toLong()),
            )
            InsightsStatRow(
                label = stringResource(R.string.insights_label_today),
                value = stringResource(
                    R.string.insights_period_value,
                    stats.wordsToday, stats.dictationsToday,
                ),
            )
            InsightsStatRow(
                label = stringResource(R.string.insights_label_this_week),
                value = stringResource(
                    R.string.insights_period_value,
                    stats.wordsThisWeek, stats.dictationsThisWeek,
                ),
            )
            InsightsStatRow(
                label = stringResource(R.string.insights_label_current_streak),
                value = numbers.format(stats.currentStreakDays.toLong()),
            )
            InsightsStatRow(
                label = stringResource(R.string.insights_label_longest_streak),
                value = numbers.format(stats.longestStreakDays.toLong()),
            )
            if (stats.hasAverageWpm()) {
                InsightsStatRow(
                    label = stringResource(R.string.insights_label_average_speed),
                    value = stringResource(
                        R.string.insights_wpm_value,
                        Math.round(stats.averageWpm()),
                    ),
                )
            }
        }
    }
}

@Composable
private fun InsightsStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun InsightsActivityCard(stats: InsightsStats) {
    AuraSurface(
        tier = AuraSurfaceTier.MonolithFlow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.insights_activity_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                text = stringResource(R.string.insights_activity_caption),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            InsightsChart(
                wordsPerDay = stats.wordsPerDay,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )
            Text(
                text = stringResource(
                    R.string.insights_activity_total, stats.wordsInActivityWindow,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun InsightsSurfacesCard(surfaces: List<InsightsStats.SurfaceTotals>) {
    AuraSurface(
        tier = AuraSurfaceTier.MonolithFlow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.insights_surfaces_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            for (surface in surfaces) {
                Text(
                    text = stringResource(
                        R.string.insights_surface_row,
                        surface.surface, surface.dictations, surface.words,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
        }
    }
}
