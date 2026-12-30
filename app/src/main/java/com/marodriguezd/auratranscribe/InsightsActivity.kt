package com.marodriguezd.auratranscribe

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.marodriguezd.auratranscribe.ui.insights.InsightsScreen
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * Insights screen: the statistics Wispr Flow surfaces on its home
 * (speaking speed, streaks, activity) computed entirely on-device from
 * [DictationHistory]. Opened by tapping the home stats card.
 *
 * Statistics whose inputs the history does not carry yet stay hidden
 * rather than estimated: the average-speed row appears only when at
 * least one entry records a real duration, and the per-surface card
 * only when entries name their surface (see [InsightsStats]).
 *
 * The screen is composed since wave 8 (§3.13, Fase B of the
 * approved migration, §4.2): the classic layout and
 * InsightsChartView are retired with it — the chart is the
 * Compose Canvas in ui/insights, carrying the peak day's
 * `secondary` accent the classic bridge never seated. The
 * statistics themselves are computed exactly as before, off the
 * UI thread, and land as snapshot state the screen reads.
 */
class InsightsActivity : AppCompatActivity() {

    private var stats by mutableStateOf<InsightsStats?>(null)
    private var historyEmpty by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    InsightsScreen(
                        stats = stats,
                        historyEmpty = historyEmpty,
                        onBack = { finish() },
                    )
                }
            }
        }

        loadStats()
    }

    /** History load + statistics run off the UI thread; the file is small
     *  but disk I/O never belongs on the main thread (StrictMode). */
    private fun loadStats() {
        Thread({
            val entries = DictationHistory.load(filesDir)
            val computed = InsightsStats.compute(
                InsightsStats.samplesFrom(entries), System.currentTimeMillis()
            )
            val empty = entries.isEmpty()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    stats = computed
                    historyEmpty = empty
                }
            }
        }, "insights-load").start()
    }
}
