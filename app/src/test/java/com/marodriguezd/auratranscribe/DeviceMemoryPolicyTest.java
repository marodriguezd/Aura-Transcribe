package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DeviceMemoryPolicyTest {

    private static final long MIB = DeviceMemoryPolicy.MIB;
    private static final long GIB = DeviceMemoryPolicy.GIB;

    @Test
    public void theBaselineTargetsFourGigabytes() {
        assertEquals(1024, DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE);
        assertEquals(4, DeviceMemoryPolicy.BASELINE_THREADS);
        assertEquals(0L, DeviceMemoryPolicy.BASELINE_IDLE_UNLOAD_MS);
    }

    @Test
    public void ramTiersSplitAtTheirInclusiveBoundaries() {
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(3L * GIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(4L * GIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(4L * GIB + 512L * MIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(0L, false));

        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(4L * GIB + 513L * MIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(6L * GIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.MID_6GB,
                DeviceMemoryPolicy.classifyTier(6L * GIB + 512L * MIB, false));

        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(6L * GIB + 513L * MIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(8L * GIB, false));
        assertEquals(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS,
                DeviceMemoryPolicy.classifyTier(12L * GIB, false));
    }

    @Test
    public void aLowRamDeviceIsAlwaysTheBaselineTier() {
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(8L * GIB, true));
        assertEquals(DeviceMemoryPolicy.RamTier.BASELINE_4GB,
                DeviceMemoryPolicy.classifyTier(-1L, false));
    }

    @Test
    public void modelFitBoundariesAreInclusiveOnTheSafeSide() {
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 400L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 600L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 600L * MIB + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 950L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.BASELINE_4GB, 950L * MIB + 1L));

        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_200L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_200L * MIB + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_800L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.MID_6GB, 1_800L * MIB + 1L));

        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 2_400L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 2_400L * MIB + 1L));
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 3_600L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.TOO_LARGE,
                DeviceMemoryPolicy.evaluateModelFit(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 3_600L * MIB + 1L));
    }

    @Test
    public void anUnknownTierBehavesLikeTheBaseline() {
        assertEquals(DeviceMemoryPolicy.ModelFit.TIGHT_WARNING,
                DeviceMemoryPolicy.evaluateModelFit(null, 700L * MIB));
        assertEquals(DeviceMemoryPolicy.ModelFit.FITS,
                DeviceMemoryPolicy.evaluateModelFit(null, 0L));
        assertEquals(0L, DeviceMemoryPolicy.idleUnloadDelayMs(null));
    }

    @Test
    public void idleUnloadDelaysMatchTheirTiers() {
        assertEquals(0L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.BASELINE_4GB));
        assertEquals(90_000L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.MID_6GB));
        assertEquals(180_000L, DeviceMemoryPolicy.idleUnloadDelayMs(DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS));
    }

    @Test
    public void tokenBudgetsClampShortDictationsAndGiveVoiceEditsTheMaximum() {
        assertEquals(48, DeviceMemoryPolicy.computeAdaptiveMaxTokens(10, false, 512));
        assertEquals(132, DeviceMemoryPolicy.computeAdaptiveMaxTokens(220, false, 512));
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, false, 1024));
        assertEquals(256, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, false, 256));
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 512));
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 1024));
        assertEquals(300, DeviceMemoryPolicy.computeAdaptiveMaxTokens(15, true, 300));
    }

    @Test
    public void aNonsensicalHardCapFallsBackToTheAdaptiveMaximum() {
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, false, 0));
        assertEquals(512, DeviceMemoryPolicy.computeAdaptiveMaxTokens(4000, true, -10));
        assertEquals(48, DeviceMemoryPolicy.computeAdaptiveMaxTokens(-5, false, 512));
    }
}
