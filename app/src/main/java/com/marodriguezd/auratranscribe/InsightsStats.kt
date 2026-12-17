package com.marodriguezd.auratranscribe

import java.lang.reflect.Field
import java.util.Calendar
import java.util.Collections
import java.util.Comparator
import java.util.LinkedHashMap

/**
 * Pure statistics over the dictation history, feeding the Insights screen
 * (Wispr Flow shows WPM, streaks and an activity heatmap on desktop; Aura's
 * home card only carries totals). No Android dependencies beyond the
 * [DictationHistory.Entry] shape, so the whole calculator is unit
 * tested on the JVM.
 *
 * The history format on `main` stores only a timestamp and the
 * text per entry. A parallel change is extending entries with optional
 * `durationMs` and `surface` fields; [samplesFrom]
 * reads those reflectively *only when the storage layer exposes
 * them*, and the dependent statistics degrade honestly when they are
 * absent: [hasAverageWpm] is `false` (the screen hides the
 * row — a speaking rate is never faked from word counts alone) and
 * [surfaceTotals] is empty (the screen hides the section).
 */
class InsightsStats private constructor(
    @JvmField val totalWords: Long,
    @JvmField val totalDictations: Int,
    @JvmField val wordsToday: Long,
    @JvmField val dictationsToday: Int,
    @JvmField val wordsThisWeek: Long,
    @JvmField val dictationsThisWeek: Int,
    /** Consecutive active days ending today (or yesterday, if today is
     *  still empty: the streak is not broken until a full day is missed). */
    @JvmField val currentStreakDays: Int,
    @JvmField val longestStreakDays: Int,
    /** Words per day for the last [ACTIVITY_DAYS] days, oldest first. */
    @JvmField val wordsPerDay: IntArray,
    @JvmField val wordsInActivityWindow: Long,
    private val averageWpmValue: Double,
    private val surfaceTotalsValue: List<SurfaceTotals>
) {

    /** One dictation reduced to what the statistics need. */
    class Sample(
        @JvmField val timestampMillis: Long,
        wordCount: Int,
        /** Recording length in milliseconds, or `<= 0` when unknown. */
        @JvmField val durationMillis: Long,
        /** Originating surface key, or `null` when unknown. */
        @JvmField val surface: String?
    ) {
        @JvmField
        val wordCount: Int = maxOf(0, wordCount)
    }

    /** Aggregated dictations and words for one surface key. */
    class SurfaceTotals(
        @JvmField val surface: String,
        @JvmField val dictations: Int,
        @JvmField val words: Long
    )

    /** True only when at least one sample carries a real recording length. */
    fun hasAverageWpm(): Boolean {
        return averageWpmValue > 0
    }

    /** Words per minute over the samples with a known duration. */
    fun averageWpm(): Double {
        return averageWpmValue
    }

    /** Per-surface totals, busiest first; empty when no sample names one. */
    fun surfaceTotals(): List<SurfaceTotals> {
        return surfaceTotalsValue
    }

    companion object {

        /** Days in the activity series, today included. */
        const val ACTIVITY_DAYS = 28

        private const val UNKNOWN_DURATION = -1L

        /**
         * Adapts stored history entries to samples. The `durationMs` and
         * `surface` fields are read reflectively so this compiles and
         * runs against the current entry shape (timestamp + text only) and
         * picks the extra data up automatically if the storage layer grows
         * those fields; any reflection failure simply leaves them unknown.
         */
        @JvmStatic
        fun samplesFrom(entries: List<DictationHistory.Entry>?): List<Sample> {
            val samples = ArrayList<Sample>()
            if (entries == null) return samples
            val durationField = entryField("durationMs")
            val surfaceField = entryField("surface")
            for (entry in entries) {
                if (entry == null) continue
                var duration = UNKNOWN_DURATION
                if (durationField != null) {
                    try {
                        duration = durationField.getLong(entry)
                    } catch (ignored: Exception) {
                        duration = UNKNOWN_DURATION
                    }
                }
                var surface: String? = null
                if (surfaceField != null) {
                    try {
                        val value = surfaceField.get(entry)
                        if (value is String) surface = value
                    } catch (ignored: Exception) {
                        surface = null
                    }
                }
                samples.add(Sample(entry.timestampMillis, entry.wordCount(), duration, surface))
            }
            return samples
        }

        private fun entryField(name: String): Field? {
            try {
                val field = DictationHistory.Entry::class.java.getField(name)
                field.isAccessible = true
                return field
            } catch (ignored: Exception) {
                return null
            }
        }

        /** Computes every statistic against the local calendar of `nowMillis`. */
        @JvmStatic
        fun compute(samples: List<Sample>?, nowMillis: Long): InsightsStats {
            val sampleList = samples ?: Collections.emptyList()

            var totalWords = 0L
            var totalDictations = 0
            val byDay = HashMap<Long, LongArray>() // dayStart -> [words, dictations]
            var durationWords = 0L
            var durationMillisTotal = 0L
            val bySurface = LinkedHashMap<String, LongArray>() // surface -> [dictations, words]

            for (sample in sampleList) {
                if (sample == null) continue
                totalDictations++
                totalWords += sample.wordCount
                val day = dayStart(sample.timestampMillis)
                var dayAgg = byDay[day]
                if (dayAgg == null) {
                    dayAgg = LongArray(2)
                    byDay[day] = dayAgg
                }
                dayAgg[0] += sample.wordCount
                dayAgg[1] += 1
                if (sample.durationMillis > 0) {
                    durationWords += sample.wordCount
                    durationMillisTotal += sample.durationMillis
                }
                if (sample.surface != null && sample.surface.isNotEmpty()) {
                    var surfaceAgg = bySurface[sample.surface]
                    if (surfaceAgg == null) {
                        surfaceAgg = LongArray(2)
                        bySurface[sample.surface] = surfaceAgg
                    }
                    surfaceAgg[0] += 1
                    surfaceAgg[1] += sample.wordCount
                }
            }

            val today = dayStart(nowMillis)
            val todayAgg = byDay[today]
            val wordsToday = if (todayAgg != null) todayAgg[0] else 0
            val dictationsToday = if (todayAgg != null) todayAgg[1].toInt() else 0

            val weekStart = weekStart(nowMillis)
            val weekEnd = addDays(weekStart, 7)
            var wordsThisWeek = 0L
            var dictationsThisWeek = 0
            for (day in byDay.entries) {
                if (day.key >= weekStart && day.key < weekEnd) {
                    wordsThisWeek += day.value[0]
                    dictationsThisWeek += day.value[1].toInt()
                }
            }

            val wordsPerDay = IntArray(ACTIVITY_DAYS)
            var windowWords = 0L
            for (i in 0 until ACTIVITY_DAYS) {
                val day = addDays(today, i - (ACTIVITY_DAYS - 1))
                val agg = byDay[day]
                val words = if (agg != null) minOf(Int.MAX_VALUE.toLong(), agg[0]).toInt() else 0
                wordsPerDay[i] = words
                windowWords += words
            }

            val wpm = if (durationMillisTotal > 0)
                durationWords * 60_000.0 / durationMillisTotal
            else
                0.0

            val surfaces = ArrayList<SurfaceTotals>()
            for (surface in bySurface.entries) {
                surfaces.add(
                    SurfaceTotals(
                        surface.key, surface.value[0].toInt(), surface.value[1]
                    )
                )
            }
            surfaces.sortWith(
                Comparator
                    .comparingInt { s: SurfaceTotals -> s.dictations }.reversed()
                    .thenComparing { s: SurfaceTotals -> s.surface }
            )

            return InsightsStats(
                totalWords, totalDictations,
                wordsToday, dictationsToday,
                wordsThisWeek, dictationsThisWeek,
                currentStreak(byDay, today), longestStreak(byDay),
                wordsPerDay, windowWords,
                wpm, Collections.unmodifiableList(surfaces)
            )
        }

        private fun currentStreak(byDay: Map<Long, LongArray>, today: Long): Int {
            var cursor = today
            if (!byDay.containsKey(cursor)) {
                cursor = addDays(cursor, -1)
                if (!byDay.containsKey(cursor)) return 0
            }
            var streak = 0
            while (byDay.containsKey(cursor)) {
                streak++
                cursor = addDays(cursor, -1)
            }
            return streak
        }

        private fun longestStreak(byDay: Map<Long, LongArray>): Int {
            if (byDay.isEmpty()) return 0
            val days = ArrayList(byDay.keys)
            Collections.sort(days)
            var longest = 1
            var run = 1
            for (i in 1 until days.size) {
                if (addDays(days[i - 1], 1) == days[i]) {
                    run++
                    longest = maxOf(longest, run)
                } else {
                    run = 1
                }
            }
            return longest
        }

        /** Local midnight at the start of the day containing `millis`. */
        @JvmStatic
        fun dayStart(millis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = millis
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        /** `dayStartMillis` shifted by whole local days (DST-safe). */
        @JvmStatic
        fun addDays(dayStartMillis: Long, days: Int): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = dayStartMillis
            cal.add(Calendar.DAY_OF_YEAR, days)
            return dayStart(cal.timeInMillis)
        }

        /** Local midnight at the start of the current calendar week, using the
         *  locale's first day of week (Monday in most of Aura's locales). */
        @JvmStatic
        fun weekStart(millis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = millis
            val shift = (cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek + 7) % 7
            return addDays(dayStart(millis), -shift)
        }
    }
}
