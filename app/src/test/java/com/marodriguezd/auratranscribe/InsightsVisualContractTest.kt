package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the Insights screen after its wave-8
 * migration (§3.13, Fase B of the approved migration, §4.2), in
 * the [RepoSource] pattern of the other contract suites: the
 * composed host, the cards' monolith seat, and the chart's
 * design seats — `primary` bars with the 4 dp top rounding and
 * the peak day's `secondary` halo, the accent the wave-2 bridge
 * left unseated — are pinned against the sources. The statistics
 * themselves keep their own suite (`InsightsStatsTest`); the
 * numbers the screen formats are computed there, not here.
 */
class InsightsVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/insights/InsightsScreen.kt"
    )

    private fun chartSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/insights/InsightsChart.kt"
    )

    @Test
    fun theActivityHostsTheComposedScreenOnTheCanvas() {
        val source = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "InsightsActivity.kt"
        )
        assertTrue(source.contains("setContent {"))
        assertTrue(source.contains("AuraTheme {"))
        assertTrue(source.contains("AuraAuroraShell {"))
        assertTrue(source.contains("InsightsScreen("))
        assertFalse(source.contains("setContentView"))
        assertFalse(source.contains("findViewById"))
        assertFalse(source.contains("R.layout.activity_insights"))
    }

    @Test
    fun theCardsAreMonolithFlowMonoliths() {
        // §3.13: the three cards rest on the flow tier at the
        // Large span (AuraSurface's default shape), outlineVariant
        // hairline — the classic AuraCard seat in Compose terms.
        val source = screenSource()
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("tier = AuraSurfaceTier.MonolithFlow"))
        assertTrue(
            RepoSource.occurrences(source, "AuraSurfaceTier.MonolithFlow") >= 3
        )
    }

    @Test
    fun theHeadlineFigureKeepsTheTabularRegister() {
        // §3.13: the protagonist figure in the headline register
        // — Type.kt's headlineMedium carries the tnum feature —
        // in `primary`.
        val source = screenSource()
        assertTrue(source.contains("MaterialTheme.typography.headlineMedium"))
        assertTrue(source.contains("color = MaterialTheme.colorScheme.primary"))
    }

    @Test
    fun theChartPaintsTheDesignSeats() {
        // §3.13: bars in `primary`, stubs and baseline in
        // `surfaceContainerHighest`, the peak day's halo in
        // `secondary`, top ends rounded 4 dp.
        val source = chartSource()
        assertTrue(source.contains("MaterialTheme.colorScheme.primary"))
        assertTrue(source.contains("MaterialTheme.colorScheme.surfaceContainerHighest"))
        assertTrue(source.contains("MaterialTheme.colorScheme.secondary"))
        assertTrue(source.contains("val topRadius = 4.dp.toPx()"))
        assertTrue(source.contains("R.string.insights_chart_description"))
    }

    @Test
    fun theChartKeepsTheClassicGeometry() {
        // The information is the classic view's: slot per day,
        // bar at 62 % of the slot, the stub floor at 3 % of the
        // height and twice the stub for the smallest real bar.
        val source = chartSource()
        assertTrue(source.contains("slot * 0.62f"))
        assertTrue(source.contains("height * 0.03f"))
        assertTrue(source.contains("stubHeight * 2f"))
    }

    @Test
    fun theHonestDegradationsSurvive() {
        // The speaking-rate row renders only behind
        // hasAverageWpm() and the surfaces card only behind a
        // non-empty surfaceTotals() — never estimated, as the
        // classic binding kept them.
        val source = screenSource()
        assertTrue(source.contains("stats.hasAverageWpm()"))
        assertTrue(source.contains("surfaces.isNotEmpty()"))
    }
}
