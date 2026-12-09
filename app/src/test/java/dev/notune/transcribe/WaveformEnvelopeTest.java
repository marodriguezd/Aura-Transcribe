package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WaveformEnvelopeTest {

    private static final float EPSILON = 0.0001f;

    @Test
    public void theWeightEnvelopePeaksAtTheCentreAndIsSymmetric() {
        int count = WaveformEnvelope.BAR_COUNT;
        assertEquals(1f, WaveformEnvelope.weight((count - 1) / 2, count), EPSILON);
        for (int i = 0; i < count / 2; i++) {
            assertEquals(WaveformEnvelope.weight(i, count),
                    WaveformEnvelope.weight(count - 1 - i, count), EPSILON);
        }
        assertTrue(WaveformEnvelope.weight(0, count) < WaveformEnvelope.weight(count / 2, count));
    }

    @Test
    public void aSingleBarHasFullWeight() {
        assertEquals(1f, WaveformEnvelope.weight(0, 1), EPSILON);
    }

    @Test
    public void theOrganicModulationStaysWithinItsBand() {
        for (int i = 0; i < WaveformEnvelope.BAR_COUNT; i++) {
            for (int t = 0; t < 40; t++) {
                float value = WaveformEnvelope.organic(i, t * 0.1f);
                assertTrue(value >= 0.8f - EPSILON);
                assertTrue(value <= 1f + EPSILON);
            }
        }
    }

    @Test
    public void silenceProducesNoTarget() {
        for (int i = 0; i < WaveformEnvelope.BAR_COUNT; i++) {
            assertEquals(0f, WaveformEnvelope.target(0f, i, WaveformEnvelope.BAR_COUNT, 0f), EPSILON);
            assertEquals(0f, WaveformEnvelope.target(-1f, i, WaveformEnvelope.BAR_COUNT, 5f), EPSILON);
        }
    }

    @Test
    public void theTargetNeverExceedsTheInputLevel() {
        for (int i = 0; i < WaveformEnvelope.BAR_COUNT; i++) {
            float target = WaveformEnvelope.target(0.7f, i, WaveformEnvelope.BAR_COUNT, 1.3f);
            assertTrue(target >= 0f);
            assertTrue(target <= 0.7f + EPSILON);
        }
    }

    @Test
    public void theIdleWaveBreathesWithoutExceedingItsCeiling() {
        int centre = WaveformEnvelope.BAR_COUNT / 2;
        float previous = WaveformEnvelope.idleTarget(centre, WaveformEnvelope.BAR_COUNT, 0f);
        boolean moved = false;
        for (int t = 1; t < 40; t++) {
            float value = WaveformEnvelope.idleTarget(centre, WaveformEnvelope.BAR_COUNT, t * 0.1f);
            assertTrue(value >= 0f);
            assertTrue(value <= WaveformEnvelope.IDLE_LEVEL + EPSILON);
            if (Math.abs(value - previous) > EPSILON) moved = true;
            previous = value;
        }
        assertTrue(moved);
    }

    @Test
    public void attackIsFasterThanDecay() {
        float rise = WaveformEnvelope.advance(0f, 1f, 1f / 60f);
        float fall = 1f - WaveformEnvelope.advance(1f, 0f, 1f / 60f);
        assertTrue(rise > fall);
    }

    @Test
    public void theFollowerNearsTheTargetWithoutOvershooting() {
        float value = 0f;
        for (int i = 0; i < 60; i++) {
            value = WaveformEnvelope.advance(value, 0.8f, 1f / 60f);
            assertTrue(value >= 0f);
            assertTrue(value <= 0.8f + EPSILON);
        }
        assertTrue(value > 0.79f);
    }

    @Test
    public void aZeroStepLeavesTheBarUntouched() {
        assertEquals(0.3f, WaveformEnvelope.advance(0.3f, 1f, 0f), EPSILON);
        assertEquals(0.3f, WaveformEnvelope.advance(0.3f, 1f, -1f), EPSILON);
    }
}
