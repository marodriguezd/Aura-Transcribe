package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Contract for {@link InsightsStats}: totals, today/week windows, streaks
 * (including across month boundaries), the 28-day series, and the honest
 * degradation of the duration/surface statistics when the history does
 * not carry that data. All timestamps are built through {@link Calendar}
 * so the expectations hold in any default time zone.
 */
public class InsightsStatsTest {

    private static long at(int year, int monthZeroBased, int day, int hour) {
        Calendar cal = Calendar.getInstance();
        cal.set(year, monthZeroBased, day, hour, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static InsightsStats.Sample sample(long timestampMillis, int words) {
        return new InsightsStats.Sample(timestampMillis, words, -1L, null);
    }

    @Test
    public void emptyAndNullHistoryYieldZeros() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        for (InsightsStats stats : Arrays.asList(
                InsightsStats.compute(Collections.emptyList(), now),
                InsightsStats.compute(null, now))) {
            assertEquals(0, stats.totalWords);
            assertEquals(0, stats.totalDictations);
            assertEquals(0, stats.wordsToday);
            assertEquals(0, stats.dictationsToday);
            assertEquals(0, stats.wordsThisWeek);
            assertEquals(0, stats.currentStreakDays);
            assertEquals(0, stats.longestStreakDays);
            assertEquals(InsightsStats.ACTIVITY_DAYS, stats.wordsPerDay.length);
            for (int words : stats.wordsPerDay) assertEquals(0, words);
            assertFalse(stats.hasAverageWpm());
            assertTrue(stats.surfaceTotals().isEmpty());
        }
    }

    @Test
    public void totalsAndSameDayAggregation() {
        long now = at(2026, Calendar.FEBRUARY, 15, 18);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        samples.add(sample(at(2026, Calendar.FEBRUARY, 15, 9), 10));
        samples.add(sample(at(2026, Calendar.FEBRUARY, 15, 12), 5));
        samples.add(sample(at(2026, Calendar.FEBRUARY, 15, 17), 3));
        samples.add(sample(at(2026, Calendar.FEBRUARY, 10, 10), 100));

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(118, stats.totalWords);
        assertEquals(4, stats.totalDictations);
        assertEquals(18, stats.wordsToday);
        assertEquals(3, stats.dictationsToday);
        // Today is the last slot of the 28-day series.
        assertEquals(18, stats.wordsPerDay[InsightsStats.ACTIVITY_DAYS - 1]);
    }

    @Test
    public void streakCrossesMonthBoundary() {
        // Active Jan 30, Jan 31, Feb 1 and Feb 2 2026; "now" is Feb 2.
        long now = at(2026, Calendar.FEBRUARY, 2, 20);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        samples.add(sample(at(2026, Calendar.JANUARY, 30, 10), 4));
        samples.add(sample(at(2026, Calendar.JANUARY, 31, 10), 4));
        samples.add(sample(at(2026, Calendar.FEBRUARY, 1, 10), 4));
        samples.add(sample(at(2026, Calendar.FEBRUARY, 2, 10), 4));

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(4, stats.currentStreakDays);
        assertEquals(4, stats.longestStreakDays);
    }

    @Test
    public void streakSurvivesAnEmptyTodayButNotTwoMissedDays() {
        long now = at(2026, Calendar.MARCH, 10, 9);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        // Run of three ending yesterday: the streak is still current.
        samples.add(sample(at(2026, Calendar.MARCH, 7, 10), 2));
        samples.add(sample(at(2026, Calendar.MARCH, 8, 10), 2));
        samples.add(sample(at(2026, Calendar.MARCH, 9, 10), 2));
        // Older isolated day: longest streak must stay 3, not merge.
        samples.add(sample(at(2026, Calendar.MARCH, 1, 10), 2));

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(3, stats.currentStreakDays);
        assertEquals(3, stats.longestStreakDays);

        // Two full days missed (nothing today or yesterday): current is 0.
        List<InsightsStats.Sample> stale = new ArrayList<>();
        stale.add(sample(at(2026, Calendar.MARCH, 5, 10), 2));
        stale.add(sample(at(2026, Calendar.MARCH, 6, 10), 2));
        InsightsStats staleStats = InsightsStats.compute(stale, now);
        assertEquals(0, staleStats.currentStreakDays);
        assertEquals(2, staleStats.longestStreakDays);
    }

    @Test
    public void weekWindowFollowsTheCalendarWeek() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        long weekStart = InsightsStats.weekStart(now);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        samples.add(sample(weekStart, 7));                    // first instant of the week
        samples.add(sample(weekStart - 1, 70));               // last instant of last week
        samples.add(sample(now, 3));                          // today

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(10, stats.wordsThisWeek);
        assertEquals(2, stats.dictationsThisWeek);
        assertEquals(80, stats.totalWords);
        assertEquals(3, stats.totalDictations);
    }

    @Test
    public void activityWindowIsExactlyTheLast28Days() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        long today = InsightsStats.dayStart(now);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        samples.add(sample(InsightsStats.addDays(today, -27) + 60_000L, 11)); // oldest slot
        samples.add(sample(InsightsStats.addDays(today, -28) + 60_000L, 99)); // outside
        samples.add(sample(now, 1));                                          // newest slot

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(11, stats.wordsPerDay[0]);
        assertEquals(1, stats.wordsPerDay[InsightsStats.ACTIVITY_DAYS - 1]);
        assertEquals(12, stats.wordsInActivityWindow);
        assertEquals(111, stats.totalWords);
    }

    @Test
    public void wpmUsesOnlySamplesWithRealDurations() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        // 120 words over two recorded minutes -> 60 wpm.
        samples.add(new InsightsStats.Sample(now, 90, 90_000L, null));
        samples.add(new InsightsStats.Sample(now, 30, 30_000L, null));
        // No duration recorded: counted in totals, excluded from the rate.
        samples.add(sample(now, 1_000));

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertTrue(stats.hasAverageWpm());
        assertEquals(60.0, stats.averageWpm(), 0.001);
        assertEquals(1_120, stats.totalWords);
    }

    @Test
    public void wpmIsHiddenWhenNoDurationExists() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        InsightsStats stats = InsightsStats.compute(
                Collections.singletonList(sample(now, 500)), now);
        assertFalse(stats.hasAverageWpm());
    }

    @Test
    public void surfaceBreakdownAggregatesAndOmitsUnknowns() {
        long now = at(2026, Calendar.FEBRUARY, 15, 12);
        List<InsightsStats.Sample> samples = new ArrayList<>();
        samples.add(new InsightsStats.Sample(now, 10, -1L, "overlay"));
        samples.add(new InsightsStats.Sample(now, 20, -1L, "overlay"));
        samples.add(new InsightsStats.Sample(now, 5, -1L, "ime"));
        samples.add(sample(now, 7)); // unknown surface: totals only

        InsightsStats stats = InsightsStats.compute(samples, now);
        assertEquals(2, stats.surfaceTotals().size());
        InsightsStats.SurfaceTotals first = stats.surfaceTotals().get(0);
        assertEquals("overlay", first.surface);
        assertEquals(2, first.dictations);
        assertEquals(30, first.words);
        assertEquals("ime", stats.surfaceTotals().get(1).surface);

        // No surface data anywhere -> the breakdown stays absent.
        InsightsStats plain = InsightsStats.compute(
                Collections.singletonList(sample(now, 3)), now);
        assertTrue(plain.surfaceTotals().isEmpty());
    }

    @Test
    public void samplesFromCurrentEntriesCarryNoInventedData() {
        List<DictationHistory.Entry> entries = new ArrayList<>();
        entries.add(new DictationHistory.Entry(at(2026, Calendar.FEBRUARY, 15, 10),
                "four word dictation here"));
        List<InsightsStats.Sample> samples = InsightsStats.samplesFrom(entries);
        assertEquals(1, samples.size());
        assertEquals(4, samples.get(0).wordCount);
        assertTrue(samples.get(0).durationMillis <= 0);
        assertTrue(samples.get(0).surface == null);
        assertTrue(InsightsStats.samplesFrom(null).isEmpty());
    }
}
