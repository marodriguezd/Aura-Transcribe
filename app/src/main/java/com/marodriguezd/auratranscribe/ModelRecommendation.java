package com.marodriguezd.auratranscribe;

import android.app.ActivityManager;
import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Which of the two first-run models a phone should be offered, from the
 * phone itself: its RAM tier ({@link DeviceMemoryPolicy}) and its
 * performance-core count (the same /sys cpufreq rule the native engine
 * uses in {@code src/engine.rs performance_core_count}).
 *
 * <p>Thresholds (initial, to validate on real hardware — A059 and a
 * low-end phone — before trusting them blindly):
 *
 * <ul>
 *   <li>{@code NEMOTRON} when the phone is above the baseline RAM tier
 *       (more than ~4.5 GB, or not a low-RAM device) <em>and</em> has at
 *       least 2 performance cores: live streaming needs sustained CPU,
 *       and the 496 MB streaming model plus its context are comfortable
 *       there.</li>
 *   <li>{@code PARAKEET} otherwise: the non-streaming 0.6B model is
 *       lighter on CPU, best for the floating bubble, and the safe
 *       default on modest phones.</li>
 * </ul>
 */
public final class ModelRecommendation {

    public enum Choice { PARAKEET, NEMOTRON }

    /** Minimum performance cores for the streaming model. */
    public static final int MIN_PERF_CORES_FOR_STREAMING = 2;

    private ModelRecommendation() { }

    /** Pure rule: RAM tier + performance cores -> recommended model. */
    public static Choice recommend(DeviceMemoryPolicy.RamTier tier, int performanceCores) {
        if (tier != null && tier != DeviceMemoryPolicy.RamTier.BASELINE_4GB
                && performanceCores >= MIN_PERF_CORES_FOR_STREAMING) {
            return Choice.NEMOTRON;
        }
        return Choice.PARAKEET;
    }

    /** Model key in {@link ModelLanguageGrades} for a recommendation. */
    public static String modelKeyFor(Choice choice) {
        return choice == Choice.NEMOTRON
                ? ModelLanguageGrades.NEMOTRON : ModelLanguageGrades.PARAKEET_V3;
    }

    /**
     * Performance-core count from a list of per-CPU max frequencies in
     * kHz, mirroring the native rule: cores at or above 70% of the fastest
     * core count, clamped to 1..4. Exposed for tests; the live path reads
     * {@code /sys} through {@link #performanceCoreCount()}.
     */
    public static int countPerformanceCores(List<Long> maxFreqsKhz) {
        if (maxFreqsKhz == null || maxFreqsKhz.isEmpty()) return -1;
        long max = 0L;
        for (Long f : maxFreqsKhz) {
            if (f != null && f > max) max = f;
        }
        if (max <= 0L) return -1;
        int fast = 0;
        for (Long f : maxFreqsKhz) {
            if (f != null && f * 10L >= max * 7L) fast++;
        }
        return Math.max(1, Math.min(4, fast));
    }

    /** Live performance-core count, same rule as the native engine. */
    public static int performanceCoreCount() {
        List<Long> freqs = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            File f = new File("/sys/devices/system/cpu/cpu" + i
                    + "/cpufreq/cpuinfo_max_freq");
            try {
                String text = new String(
                        java.nio.file.Files.readAllBytes(f.toPath())).trim();
                freqs.add(Long.parseLong(text));
            } catch (Exception ignored) {
                // A CPU without a cpufreq entry simply does not count.
            }
        }
        int counted = countPerformanceCores(freqs);
        if (counted > 0) return counted;
        return Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
    }

    /** RAM tier of this phone, via ActivityManager. */
    public static DeviceMemoryPolicy.RamTier ramTier(Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return DeviceMemoryPolicy.classifyTier(info.totalMem, am.isLowRamDevice());
    }

    /** Recommended first-run model for this phone. */
    public static Choice recommendForDevice(Context context) {
        return recommend(ramTier(context), performanceCoreCount());
    }
}
