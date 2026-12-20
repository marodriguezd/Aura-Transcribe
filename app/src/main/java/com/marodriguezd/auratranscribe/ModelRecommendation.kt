package com.marodriguezd.auratranscribe

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.nio.file.Files

/**
 * Which of the two first-run models a phone should be offered, from the
 * phone itself: its RAM tier ([DeviceMemoryPolicy]) and its
 * performance-core count (the same /sys cpufreq rule the native engine
 * uses in `src/engine.rs performance_core_count`).
 *
 * Thresholds (initial, to validate on real hardware — A059 and a
 * low-end phone — before trusting them blindly):
 *
 * - `NEMOTRON` when the phone is above the baseline RAM tier
 *   (more than ~4.5 GB, or not a low-RAM device) *and* has at
 *   least 2 performance cores: live streaming needs sustained CPU,
 *   and the 496 MB streaming model plus its context are comfortable
 *   there.
 * - `NANO` otherwise: the non-streaming Cohere Transcribe 2 Nano is
 *   lighter on CPU, best for the floating bubble, and the safe
 *   default on modest phones. (This fallback was Parakeet TDT v3
 *   until the 1.3.10 Nano migration, 2026-12-20.)
 */
object ModelRecommendation {

    enum class Choice { NANO, NEMOTRON }

    /** Minimum performance cores for the streaming model. */
    const val MIN_PERF_CORES_FOR_STREAMING = 2

    /** Pure rule: RAM tier + performance cores -> recommended model. */
    @JvmStatic
    fun recommend(tier: DeviceMemoryPolicy.RamTier?, performanceCores: Int): Choice {
        if (tier != null && tier != DeviceMemoryPolicy.RamTier.BASELINE_4GB
            && performanceCores >= MIN_PERF_CORES_FOR_STREAMING
        ) {
            return Choice.NEMOTRON
        }
        return Choice.NANO
    }

    /** Model key in [ModelLanguageGrades] for a recommendation. */
    @JvmStatic
    fun modelKeyFor(choice: Choice?): String =
        if (choice == Choice.NEMOTRON) {
            ModelLanguageGrades.NEMOTRON
        } else {
            ModelLanguageGrades.COHERE
        }

    /**
     * Performance-core count from a list of per-CPU max frequencies in
     * kHz, mirroring the native rule: cores at or above 70% of the fastest
     * core count, clamped to 1..4. Exposed for tests; the live path reads
     * `/sys` through [performanceCoreCount].
     */
    @JvmStatic
    fun countPerformanceCores(maxFreqsKhz: List<Long?>?): Int {
        if (maxFreqsKhz == null || maxFreqsKhz.isEmpty()) return -1
        var max = 0L
        for (f in maxFreqsKhz) {
            if (f != null && f > max) max = f
        }
        if (max <= 0L) return -1
        var fast = 0
        for (f in maxFreqsKhz) {
            if (f != null && f * 10L >= max * 7L) fast++
        }
        return Math.max(1, Math.min(4, fast))
    }

    /** Live performance-core count, same rule as the native engine. */
    @JvmStatic
    fun performanceCoreCount(): Int {
        val freqs = ArrayList<Long>()
        for (i in 0 until 64) {
            val f = File(
                "/sys/devices/system/cpu/cpu" + i
                    + "/cpufreq/cpuinfo_max_freq",
            )
            try {
                val text = String(Files.readAllBytes(f.toPath())).trim { it <= ' ' }
                freqs.add(text.toLong())
            } catch (ignored: Exception) {
                // A CPU without a cpufreq entry simply does not count.
            }
        }
        val counted = countPerformanceCores(freqs)
        if (counted > 0) return counted
        return Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()))
    }

    /** RAM tier of this phone, via ActivityManager. */
    @JvmStatic
    fun ramTier(context: Context): DeviceMemoryPolicy.RamTier {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager?
        if (am == null) return DeviceMemoryPolicy.RamTier.BASELINE_4GB
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return DeviceMemoryPolicy.classifyTier(info.totalMem, am.isLowRamDevice)
    }

    /** Recommended first-run model for this phone. */
    @JvmStatic
    fun recommendForDevice(context: Context): Choice =
        recommend(ramTier(context), performanceCoreCount())
}
