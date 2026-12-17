package com.marodriguezd.auratranscribe

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.text.NumberFormat

/**
 * Insights screen: the statistics Wispr Flow surfaces on its home
 * (speaking speed, streaks, activity) computed entirely on-device from
 * [DictationHistory]. Opened by tapping the home stats card.
 *
 * Statistics whose inputs the history does not carry yet stay hidden
 * rather than estimated: the average-speed row appears only when at
 * least one entry records a real duration, and the per-surface card
 * only when entries name their surface (see [InsightsStats]).
 */
class InsightsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_insights)

        SystemBars.pad(findViewById(R.id.insights_root))

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        if (toolbar != null) toolbar.setNavigationOnClickListener { finish() }

        loadStats()
    }

    /** History load + statistics run off the UI thread; the file is small
     *  but disk I/O never belongs on the main thread (StrictMode). */
    private fun loadStats() {
        Thread({
            val entries = DictationHistory.load(filesDir)
            val stats = InsightsStats.compute(
                InsightsStats.samplesFrom(entries), System.currentTimeMillis()
            )
            val empty = entries.isEmpty()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    bind(stats, empty)
                }
            }
        }, "insights-load").start()
    }

    private fun bind(stats: InsightsStats, empty: Boolean) {
        val emptyText = findViewById<TextView>(R.id.text_insights_empty)
        val content = findViewById<View>(R.id.layout_insights_content)
        emptyText.visibility = if (empty) View.VISIBLE else View.GONE
        content.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) return

        val numbers = NumberFormat.getIntegerInstance()
        setText(R.id.text_insights_total_words, numbers.format(stats.totalWords))
        setText(R.id.text_insights_total_dictations, numbers.format(stats.totalDictations.toLong()))
        setText(
            R.id.text_insights_today, getString(
                R.string.insights_period_value,
                stats.wordsToday, stats.dictationsToday
            )
        )
        setText(
            R.id.text_insights_week, getString(
                R.string.insights_period_value,
                stats.wordsThisWeek, stats.dictationsThisWeek
            )
        )
        setText(R.id.text_insights_streak_current, numbers.format(stats.currentStreakDays.toLong()))
        setText(R.id.text_insights_streak_longest, numbers.format(stats.longestStreakDays.toLong()))

        val wpmRow = findViewById<View>(R.id.row_insights_wpm)
        if (stats.hasAverageWpm()) {
            wpmRow.visibility = View.VISIBLE
            setText(
                R.id.text_insights_wpm, getString(
                    R.string.insights_wpm_value,
                    Math.round(stats.averageWpm())
                )
            )
        } else {
            wpmRow.visibility = View.GONE
        }

        val chart = findViewById<InsightsChartView>(R.id.chart_insights_activity)
        chart.setValues(stats.wordsPerDay)
        setText(
            R.id.text_insights_activity_total, getString(
                R.string.insights_activity_total, stats.wordsInActivityWindow
            )
        )

        val surfacesCard = findViewById<View>(R.id.card_insights_surfaces)
        val surfaces = stats.surfaceTotals()
        if (surfaces.isEmpty()) {
            surfacesCard.visibility = View.GONE
        } else {
            surfacesCard.visibility = View.VISIBLE
            val container = findViewById<LinearLayout>(R.id.layout_insights_surfaces)
            container.removeAllViews()
            for (surface in surfaces) {
                val row = TextView(this)
                row.text = getString(
                    R.string.insights_surface_row,
                    surface.surface, surface.dictations, surface.words
                )
                row.setPadding(0, dp(6), 0, dp(6))
                container.addView(row)
            }
        }
    }

    private fun setText(viewId: Int, text: String) {
        val view = findViewById<TextView>(viewId)
        if (view != null) view.text = text
    }

    private fun dp(value: Int): Int {
        return Math.round(value * resources.displayMetrics.density)
    }
}
