package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class RefinementActivationTest {

    private static final long MIB = 1024L * 1024L;

    private static LocalLlmModelStore.ModelEntry entry(String name, long sizeBytes) {
        return new LocalLlmModelStore.ModelEntry(name, sizeBytes);
    }

    private static List<LocalLlmModelStore.ModelEntry> list(
            LocalLlmModelStore.ModelEntry... entries) {
        return new ArrayList<>(Arrays.asList(entries));
    }

    @Test
    public void nothingPresentChoosesNothing() {
        assertNull(RefinementActivation.chooseModel(
                list(), "qwen3-0.6b.litertlm", DeviceMemoryPolicy.RamTier.BASELINE_4GB));
        assertNull(RefinementActivation.chooseModel(
                null, "qwen3-0.6b.litertlm", DeviceMemoryPolicy.RamTier.BASELINE_4GB));
    }

    @Test
    public void activeModelWinsOverSmallerOnes() {
        // The model the user already selected stays the one activation
        // would use; a smaller file sitting next to it changes nothing.
        List<LocalLlmModelStore.ModelEntry> present = list(
                entry("qwen3-0.6b.litertlm", 400 * MIB),
                entry("qwen3-1.7b.litertlm", 900 * MIB));
        assertEquals("qwen3-1.7b.litertlm", RefinementActivation.chooseModel(
                present, "qwen3-1.7b.litertlm", DeviceMemoryPolicy.RamTier.MID_6GB));
    }

    @Test
    public void tooLargeActiveModelFallsBackToSmallestFitting() {
        // 1 900 MiB is TOO_LARGE on a baseline device (tight max 950 MiB):
        // the active pick must not be offered, the small one is.
        List<LocalLlmModelStore.ModelEntry> present = list(
                entry("smollm3-3b.litertlm", 1900 * MIB),
                entry("qwen3-0.6b.litertlm", 400 * MIB));
        assertEquals("qwen3-0.6b.litertlm", RefinementActivation.chooseModel(
                present, "smollm3-3b.litertlm", DeviceMemoryPolicy.RamTier.BASELINE_4GB));
    }

    @Test
    public void onlyTooLargeModelsChooseNothing() {
        List<LocalLlmModelStore.ModelEntry> present = list(
                entry("smollm3-3b.litertlm", 1900 * MIB));
        assertNull(RefinementActivation.chooseModel(
                present, "", DeviceMemoryPolicy.RamTier.BASELINE_4GB));
    }

    @Test
    public void withoutActiveModelTheSmallestFittingWins() {
        List<LocalLlmModelStore.ModelEntry> present = list(
                entry("qwen3-1.7b.litertlm", 900 * MIB),
                entry("qwen3-0.6b.litertlm", 400 * MIB));
        assertEquals("qwen3-0.6b.litertlm", RefinementActivation.chooseModel(
                present, "", DeviceMemoryPolicy.RamTier.MID_6GB));
    }

    @Test
    public void tightWarningStillCountsAsUsable() {
        // 900 MiB on a baseline device is TIGHT_WARNING, not TOO_LARGE:
        // the local stage warns but runs, so the offer may use it.
        List<LocalLlmModelStore.ModelEntry> present = list(
                entry("qwen3-1.7b.litertlm", 900 * MIB));
        assertEquals("qwen3-1.7b.litertlm", RefinementActivation.chooseModel(
                present, "", DeviceMemoryPolicy.RamTier.BASELINE_4GB));
    }
}
