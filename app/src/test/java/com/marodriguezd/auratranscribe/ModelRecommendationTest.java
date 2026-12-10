package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class ModelRecommendationTest {

    @Test
    public void baselineTierAlwaysGetsParakeet() {
        assertEquals(ModelRecommendation.Choice.PARAKEET,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.BASELINE_4GB, 4));
        assertEquals(ModelRecommendation.Choice.PARAKEET,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.BASELINE_4GB, 1));
    }

    @Test
    public void midAndHighTiersWithTwoPerfCoresGetNemotron() {
        assertEquals(ModelRecommendation.Choice.NEMOTRON,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.MID_6GB, 2));
        assertEquals(ModelRecommendation.Choice.NEMOTRON,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 4));
    }

    @Test
    public void onePerfCoreIsNotEnoughForStreamingEvenWithRam() {
        assertEquals(ModelRecommendation.Choice.PARAKEET,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS, 1));
        assertEquals(ModelRecommendation.Choice.PARAKEET,
                ModelRecommendation.recommend(
                        DeviceMemoryPolicy.RamTier.MID_6GB, 0));
    }

    @Test
    public void nullTierFallsBackToParakeet() {
        assertEquals(ModelRecommendation.Choice.PARAKEET,
                ModelRecommendation.recommend(null, 4));
    }

    @Test
    public void perfCoreCountMirrorsTheNativeSeventyPercentRule() {
        // 4 fast + 4 slow cores: only the fast cluster counts.
        assertEquals(4, ModelRecommendation.countPerformanceCores(Arrays.asList(
                3000000L, 3000000L, 3000000L, 3000000L,
                1800000L, 1800000L, 1800000L, 1800000L)));
        // A single core at 69% of the max does not count as fast.
        assertEquals(1, ModelRecommendation.countPerformanceCores(Arrays.asList(
                3000000L, 2070000L)));
        // Exactly 70% counts.
        assertEquals(2, ModelRecommendation.countPerformanceCores(Arrays.asList(
                3000000L, 2100000L)));
        // Clamped to 4 even with 8 fast cores.
        assertEquals(4, ModelRecommendation.countPerformanceCores(Arrays.asList(
                2800000L, 2800000L, 2800000L, 2800000L,
                2800000L, 2800000L, 2800000L, 2800000L)));
        assertEquals(-1, ModelRecommendation.countPerformanceCores(null));
        assertEquals(-1, ModelRecommendation.countPerformanceCores(
                Arrays.<Long>asList()));
    }

    @Test
    public void choiceMapsToTheRightModelKey() {
        assertEquals(ModelLanguageGrades.PARAKEET_V3,
                ModelRecommendation.modelKeyFor(ModelRecommendation.Choice.PARAKEET));
        assertEquals(ModelLanguageGrades.NEMOTRON,
                ModelRecommendation.modelKeyFor(ModelRecommendation.Choice.NEMOTRON));
    }
}
