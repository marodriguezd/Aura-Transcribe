package com.marodriguezd.auratranscribe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure statistics over the dictation history, feeding the Insights screen
 * (Wispr Flow shows WPM, streaks and an activity heatmap on desktop; Aura's
 * home card only carries totals). No Android dependencies beyond the
 * {@link DictationHistory.Entry} shape, so the whole calculator is unit
 * tested on the JVM.
 *
 * <p>The history format on {@code main} stores only a timestamp and the
 * text per entry. A parallel change is extending entries with optional
 * {@code durationMs} and {@code surface} fields; {@link #samplesFrom}
 * reads those reflectively <em>only when the storage layer exposes
 * them</em>, and the dependent statistics degrade honestly when they are
 * absent: {@link #hasAverageWpm()} is {@code false} (the screen hides the
 * row — a speaking rate is never faked from word counts alone) and
 * {@link #surfaceTotals()} is empty (the screen hides the section).
 */
public final class InsightsStats {

    /** Days in the activity series, today included. */
    public static final int ACTIVITY_DAYS = 28;

    private static final long UNKNOWN_DURATION = -1L;

    /** One dictation reduced to what the statistics need. */
    public static final class Sample {
        public final long timestampMillis;
        public final int wordCount;
        /** Recording length in milliseconds, or {@code <= 0} when unknown. */
        public final long durationMillis;
        /** Originating surface key, or {@code null} when unknown. */
        public final String surface;

        public Sample(long timestampMillis, int wordCount, long durationMillis, String surface) {
            this.timestampMillis = timestampMillis;
            this.wordCount = Math.max(0, wordCount);
            this.durationMillis = durationMillis;
            this.surface = surface;
        }
    }

    /** Aggregated dictations and words for one surface key. */
    public static final class SurfaceTotals {
        public final String surface;
        public final int dictations;
        public final long words;

        public SurfaceTotals(String surface, int dictations, long words) {
            this.surface = surface;
            this.dictations = dictations;
            this.words = words;
        }
    }

    public final long totalWords;
    public final int totalDictations;
    public final long wordsToday;
    public final int dictationsToday;
    public final long wordsThisWeek;
    public final int dictationsThisWeek;
    /** Consecutive active days ending today (or yesterday, if today is
     *  still empty: the streak is not broken until a full day is missed). */
    public final int currentStreakDays;
    public final int longestStreakDays;
    /** Words per day for the last {@link #ACTIVITY_DAYS} days, oldest first. */
    public final int[] wordsPerDay;
    public final long wordsInActivityWindow;
    private final double averageWpm;
    private final List<SurfaceTotals> surfaceTotals;

    private InsightsStats(long totalWords, int totalDictations,
                          long wordsToday, int dictationsToday,
                          long wordsThisWeek, int dictationsThisWeek,
                          int currentStreakDays, int longestStreakDays,
                          int[] wordsPerDay, long wordsInActivityWindow,
                          double averageWpm, List<SurfaceTotals> surfaceTotals) {
        this.totalWords = totalWords;
        this.totalDictations = totalDictations;
        this.wordsToday = wordsToday;
        this.dictationsToday = dictationsToday;
        this.wordsThisWeek = wordsThisWeek;
        this.dictationsThisWeek = dictationsThisWeek;
        this.currentStreakDays = currentStreakDays;
        this.longestStreakDays = longestStreakDays;
        this.wordsPerDay = wordsPerDay;
        this.wordsInActivityWindow = wordsInActivityWindow;
        this.averageWpm = averageWpm;
        this.surfaceTotals = surfaceTotals;
    }

    /** True only when at least one sample carries a real recording length. */
    public boolean hasAverageWpm() {
        return averageWpm > 0;
    }

    /** Words per minute over the samples with a known duration. */
    public double averageWpm() {
        return averageWpm;
    }

    /** Per-surface totals, busiest first; empty when no sample names one. */
    public List<SurfaceTotals> surfaceTotals() {
        return surfaceTotals;
    }

    /**
     * Adapts stored history entries to samples. The {@code durationMs} and
     * {@code surface} fields are read reflectively so this compiles and
     * runs against the current entry shape (timestamp + text only) and
     * picks the extra data up automatically if the storage layer grows
     * those fields; any reflection failure simply leaves them unknown.
     */
    public static List<Sample> samplesFrom(List<DictationHistory.Entry> entries) {
        List<Sample> samples = new ArrayList<>();
        if (entries == null) return samples;
        Field durationField = entryField("durationMs");
        Field surfaceField = entryField("surface");
        for (DictationHistory.Entry entry : entries) {
            if (entry == null) continue;
            long duration = UNKNOWN_DURATION;
            if (durationField != null) {
                try {
                    duration = durationField.getLong(entry);
                } catch (Exception ignored) {
                    duration = UNKNOWN_DURATION;
                }
            }
            String surface = null;
            if (surfaceField != null) {
                try {
                    Object value = surfaceField.get(entry);
                    if (value instanceof String) surface = (String) value;
                } catch (Exception ignored) {
                    surface = null;
                }
            }
            samples.add(new Sample(entry.timestampMillis, entry.wordCount(), duration, surface));
        }
        return samples;
    }

    private static Field entryField(String name) {
        try {
            Field field = DictationHistory.Entry.class.getField(name);
            field.setAccessible(true);
            return field;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Computes every statistic against the local calendar of {@code nowMillis}. */
    public static InsightsStats compute(List<Sample> samples, long nowMillis) {
        if (samples == null) samples = Collections.emptyList();

        long totalWords = 0;
        int totalDictations = 0;
        Map<Long, long[]> byDay = new HashMap<>(); // dayStart -> [words, dictations]
        long durationWords = 0;
        long durationMillisTotal = 0;
        Map<String, long[]> bySurface = new LinkedHashMap<>(); // surface -> [dictations, words]

        for (Sample sample : samples) {
            if (sample == null) continue;
            totalDictations++;
            totalWords += sample.wordCount;
            long day = dayStart(sample.timestampMillis);
            long[] dayAgg = byDay.get(day);
            if (dayAgg == null) {
                dayAgg = new long[2];
                byDay.put(day, dayAgg);
            }
            dayAgg[0] += sample.wordCount;
            dayAgg[1] += 1;
            if (sample.durationMillis > 0) {
                durationWords += sample.wordCount;
                durationMillisTotal += sample.durationMillis;
            }
            if (sample.surface != null && !sample.surface.isEmpty()) {
                long[] surfaceAgg = bySurface.get(sample.surface);
                if (surfaceAgg == null) {
                    surfaceAgg = new long[2];
                    bySurface.put(sample.surface, surfaceAgg);
                }
                surfaceAgg[0] += 1;
                surfaceAgg[1] += sample.wordCount;
            }
        }

        long today = dayStart(nowMillis);
        long[] todayAgg = byDay.get(today);
        long wordsToday = todayAgg != null ? todayAgg[0] : 0;
        int dictationsToday = todayAgg != null ? (int) todayAgg[1] : 0;

        long weekStart = weekStart(nowMillis);
        long weekEnd = addDays(weekStart, 7);
        long wordsThisWeek = 0;
        int dictationsThisWeek = 0;
        for (Map.Entry<Long, long[]> day : byDay.entrySet()) {
            if (day.getKey() >= weekStart && day.getKey() < weekEnd) {
                wordsThisWeek += day.getValue()[0];
                dictationsThisWeek += (int) day.getValue()[1];
            }
        }

        int[] wordsPerDay = new int[ACTIVITY_DAYS];
        long windowWords = 0;
        for (int i = 0; i < ACTIVITY_DAYS; i++) {
            long day = addDays(today, i - (ACTIVITY_DAYS - 1));
            long[] agg = byDay.get(day);
            int words = agg != null ? (int) Math.min(Integer.MAX_VALUE, agg[0]) : 0;
            wordsPerDay[i] = words;
            windowWords += words;
        }

        double wpm = durationMillisTotal > 0
                ? durationWords * 60_000.0 / durationMillisTotal
                : 0;

        List<SurfaceTotals> surfaces = new ArrayList<>();
        for (Map.Entry<String, long[]> surface : bySurface.entrySet()) {
            surfaces.add(new SurfaceTotals(
                    surface.getKey(), (int) surface.getValue()[0], surface.getValue()[1]));
        }
        surfaces.sort(Comparator
                .comparingInt((SurfaceTotals s) -> s.dictations).reversed()
                .thenComparing(s -> s.surface));

        return new InsightsStats(
                totalWords, totalDictations,
                wordsToday, dictationsToday,
                wordsThisWeek, dictationsThisWeek,
                currentStreak(byDay, today), longestStreak(byDay),
                wordsPerDay, windowWords,
                wpm, Collections.unmodifiableList(surfaces));
    }

    private static int currentStreak(Map<Long, long[]> byDay, long today) {
        long cursor = today;
        if (!byDay.containsKey(cursor)) {
            cursor = addDays(cursor, -1);
            if (!byDay.containsKey(cursor)) return 0;
        }
        int streak = 0;
        while (byDay.containsKey(cursor)) {
            streak++;
            cursor = addDays(cursor, -1);
        }
        return streak;
    }

    private static int longestStreak(Map<Long, long[]> byDay) {
        if (byDay.isEmpty()) return 0;
        List<Long> days = new ArrayList<>(byDay.keySet());
        Collections.sort(days);
        int longest = 1;
        int run = 1;
        for (int i = 1; i < days.size(); i++) {
            if (addDays(days.get(i - 1), 1) == days.get(i)) {
                run++;
                longest = Math.max(longest, run);
            } else {
                run = 1;
            }
        }
        return longest;
    }

    /** Local midnight at the start of the day containing {@code millis}. */
    static long dayStart(long millis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(millis);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** {@code dayStartMillis} shifted by whole local days (DST-safe). */
    static long addDays(long dayStartMillis, int days) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(dayStartMillis);
        cal.add(Calendar.DAY_OF_YEAR, days);
        return dayStart(cal.getTimeInMillis());
    }

    /** Local midnight at the start of the current calendar week, using the
     *  locale's first day of week (Monday in most of Aura's locales). */
    static long weekStart(long millis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(millis);
        int shift = (cal.get(Calendar.DAY_OF_WEEK) - cal.getFirstDayOfWeek() + 7) % 7;
        return addDays(dayStart(millis), -shift);
    }
}
