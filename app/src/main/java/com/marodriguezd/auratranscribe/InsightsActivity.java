package com.marodriguezd.auratranscribe;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

import java.text.NumberFormat;
import java.util.List;

/**
 * Insights screen: the statistics Wispr Flow surfaces on its home
 * (speaking speed, streaks, activity) computed entirely on-device from
 * {@link DictationHistory}. Opened by tapping the home stats card.
 *
 * <p>Statistics whose inputs the history does not carry yet stay hidden
 * rather than estimated: the average-speed row appears only when at
 * least one entry records a real duration, and the per-surface card
 * only when entries name their surface (see {@link InsightsStats}).
 */
public class InsightsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_insights);

        SystemBars.pad(findViewById(R.id.insights_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        loadStats();
    }

    /** History load + statistics run off the UI thread; the file is small
     *  but disk I/O never belongs on the main thread (StrictMode). */
    private void loadStats() {
        new Thread(() -> {
            List<DictationHistory.Entry> entries = DictationHistory.load(getFilesDir());
            final InsightsStats stats = InsightsStats.compute(
                    InsightsStats.samplesFrom(entries), System.currentTimeMillis());
            final boolean empty = entries.isEmpty();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                bind(stats, empty);
            });
        }, "insights-load").start();
    }

    private void bind(InsightsStats stats, boolean empty) {
        TextView emptyText = findViewById(R.id.text_insights_empty);
        View content = findViewById(R.id.layout_insights_content);
        emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
        content.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) return;

        NumberFormat numbers = NumberFormat.getIntegerInstance();
        setText(R.id.text_insights_total_words, numbers.format(stats.totalWords));
        setText(R.id.text_insights_total_dictations, numbers.format(stats.totalDictations));
        setText(R.id.text_insights_today, getString(R.string.insights_period_value,
                stats.wordsToday, stats.dictationsToday));
        setText(R.id.text_insights_week, getString(R.string.insights_period_value,
                stats.wordsThisWeek, stats.dictationsThisWeek));
        setText(R.id.text_insights_streak_current, numbers.format(stats.currentStreakDays));
        setText(R.id.text_insights_streak_longest, numbers.format(stats.longestStreakDays));

        View wpmRow = findViewById(R.id.row_insights_wpm);
        if (stats.hasAverageWpm()) {
            wpmRow.setVisibility(View.VISIBLE);
            setText(R.id.text_insights_wpm, getString(R.string.insights_wpm_value,
                    Math.round(stats.averageWpm())));
        } else {
            wpmRow.setVisibility(View.GONE);
        }

        InsightsChartView chart = findViewById(R.id.chart_insights_activity);
        chart.setValues(stats.wordsPerDay);
        setText(R.id.text_insights_activity_total, getString(
                R.string.insights_activity_total, stats.wordsInActivityWindow));

        View surfacesCard = findViewById(R.id.card_insights_surfaces);
        List<InsightsStats.SurfaceTotals> surfaces = stats.surfaceTotals();
        if (surfaces.isEmpty()) {
            surfacesCard.setVisibility(View.GONE);
        } else {
            surfacesCard.setVisibility(View.VISIBLE);
            LinearLayout container = findViewById(R.id.layout_insights_surfaces);
            container.removeAllViews();
            for (InsightsStats.SurfaceTotals surface : surfaces) {
                TextView row = new TextView(this);
                row.setText(getString(R.string.insights_surface_row,
                        surface.surface, surface.dictations, surface.words));
                row.setPadding(0, dp(6), 0, dp(6));
                container.addView(row);
            }
        }
    }

    private void setText(int viewId, String text) {
        TextView view = findViewById(viewId);
        if (view != null) view.setText(text);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
