package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.insights.InsightsScreen
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.Locale
import java.util.TimeZone

/**
 * The Insights screen with a month of history behind it (wave 8,
 * §3.13 Fase B): the metrics card with its tabular protagonist
 * figure and the speaking-rate row (the samples carry real
 * durations), the activity card with the composed chart — bars
 * in `primary`, the peak day (three days back) wearing its
 * `secondary` halo — and the per-surface card. The statistics
 * are computed by the production [InsightsStats] over fixed
 * samples against a fixed "now", so the render is deterministic;
 * the numbers' correctness is the JVM suite's, the render proves
 * composition and colour.
 */
@PreviewTest
@Preview(
    name = "Insights, dark Verdigris",
    showBackground = true,
    widthDp = 360,
    heightDp = 920,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun InsightsScreenshotTest() {
    Locale.setDefault(Locale.US)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    // 2026-01-01 10:00 UTC; every sample sits at the same hour
    // on its own day, so the day buckets are exact.
    val now = 1_767_261_600_000L
    val day = 86_400_000L
    fun sample(daysAgo: Long, words: Int, durationMillis: Long, surface: String?) =
        InsightsStats.Sample(now - daysAgo * day, words, durationMillis, surface)
    val stats = InsightsStats.compute(
        listOf(
            sample(0, 120, 60_000, "bubble"),
            sample(0, 45, 30_000, "ime"),
            sample(1, 210, 120_000, "bubble"),
            sample(3, 480, 240_000, "bubble"),
            sample(3, 160, 90_000, "ime"),
            sample(5, 90, 0, null),
            sample(8, 300, 150_000, "bubble"),
            sample(12, 60, 0, null),
            sample(20, 180, 100_000, "ime"),
            sample(27, 75, 45_000, "bubble"),
        ),
        now,
    )
    AuraTheme(darkTheme = true) {
        AuraAuroraShell {
            InsightsScreen(
                stats = stats,
                historyEmpty = false,
                onBack = {},
            )
        }
    }
}
