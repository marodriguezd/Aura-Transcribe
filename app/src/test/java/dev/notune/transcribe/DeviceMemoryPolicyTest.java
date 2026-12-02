package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Pure-JVM tests for {@link DeviceMemoryPolicy}: universal 4 GB baseline
 * defaults, RAM tier classification, model-fit OOM thresholds, idle auto-unload
 * delays, and adaptive token budgeting.
 */
public class DeviceMemoryPolicyTest {

    @Test
    public void universalBaselineDefaultsMatch4GbTarget() {
        assertEquals(1024, DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE);
        assertEquals(4, DeviceMemoryPolicy.BASELINE_THREADS);
        assertEquals(30_000L, DeviceMemoryPolicy.BASELINE_IDLE_UNLOAD_MS);
    }

    @Test
    public void classifiesRamTiersAndLowRamFlagAccurately() {
        long gib = DeviceMemoryPolicy.GIB;
        long mib = DeviceMemoryPolicy.MIB;

        // 3 GB, 4 GB, and exact 4.5 GiB boundary -> BASELINE_4GB
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(3L * gib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(4L * gib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(4L * gib + 512L * mib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(0L, false));

        // 6 GB and exact 6.5 GiB boundary -> MID_6GB
        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(4L * gib + 513L * mib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(6L * gib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(6L * gib + 512L * mib, false));

        // 8 GB+ -> HIGH_8GB_PLUS
        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(6L * gib + 513L * mib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(8L * gib, false));
        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(12L * gib, false));

        // isLowRamDevice always forces BASELINE_4GB regardless of totalRamBytes
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(8L * gib, true));
    }

    @Test
    public void evaluatesModelFitBoundariesAcrossAllTiers() {
        long mib = DeviceMemoryPolicy.MIB;

        // BASELINE_4GB: <= 600 MiB FITS, <= 950 MiB TIGHT_WARNING, > 950 MiB TOO_LARGE
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 400L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 600L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 600L * mib + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 950L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 950L * mib + 1L));

        // MID_6GB: <= 1200 MiB FITS, <= 1800 MiB TIGHT_WARNING, > 1800 MiB TOO_LARGE
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_200L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_200L * mib + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_800L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_800L * mib + 1L));

        // HIGH_8GB_PLUS: <= 2400 MiB FITS, <= 3600 MiB TIGHT_WARNING, > 3600 MiB TOO_LARGE
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 2_400L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 2_400L * mib + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 3_600L * mib));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 3_600L * mib + 1L));
    }

    @Test
    public void idleUnloadDelaysMatchRamTiers() {
        assertEquals(30_000L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.BASELINE_4GB));
        assertEquals(90_000L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.MID_6GB));
        assertEquals(180_000L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS));
        assertEquals(30_000L, DeviceMemoryPolicy.idleUnloadDelayMs(null));
    }

    @Test
    public void adaptiveTokenBudgetClampsShortDictationsAndAllowsVoiceEdits() {
        // Very short dictation clamps to floor 48
        assertEquals(48, DeviceMemoryPolicy.computeAdaptiveMaxTokens(10, false, 512));
        // Medium dictation: ceil(220 / 2.2) + 32 = 100 + 32 = 132
        assertEquals(132, DeviceMemoryPolicy.computeAdaptiveMaxTokens(220, false, 512));
        // Long dictation caps at min(hardMaxTokens, 512)
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, false, 1024));
        assertEquals(256, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, false, 256));

        // Voice Edit Mode uses full min(hardMaxTokens, 512) even for short commands
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 512));
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 1024));
        assertEquals(300, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 300));
    }
}
