package com.marodriguezd.auratranscribe;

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
    public void theTargetStaysWithinTheUnitRange() {
        float[] levels = {0.1f, 0.35f, 0.7f, 1f};
        for (float level : levels) {
            for (int i = 0; i < WaveformEnvelope.BAR_COUNT; i++) {
                float target = WaveformEnvelope.target(level, i, WaveformEnvelope.BAR_COUNT, 1.3f);
                assertTrue(target >= 0f);
                assertTrue(target <= 1f + EPSILON);
            }
        }
    }

    @Test
    public void shapingIsZeroAtSilence() {
        assertEquals(0f, WaveformEnvelope.shape(0f), EPSILON);
        assertEquals(0f, WaveformEnvelope.shape(-1f), EPSILON);
    }

    @Test
    public void shapingExpandsQuietSpeech() {
        // The old linear map drew engine level 0.2 at 20% of the bar range;
        // the shaped map must put normal speech well into the visible range.
        assertTrue(WaveformEnvelope.shape(0.05f) > 0.15f);
        assertTrue(WaveformEnvelope.shape(0.2f) > 0.5f);
        assertTrue(WaveformEnvelope.shape(0.2f) > 2f * 0.2f);
    }

    @Test
    public void shapingIsMonotonicAndNeverPinsAtFullScale() {
        float previous = WaveformEnvelope.shape(0f);
        for (int step = 1; step <= 20; step++) {
            float value = WaveformEnvelope.shape(step / 20f);
            assertTrue(value > previous);
            previous = value;
        }
        assertTrue(WaveformEnvelope.shape(1f) > 0.95f);
        assertTrue(WaveformEnvelope.shape(1f) < 1f);
    }

    @Test
    public void shapingCompressesTheTopEnd() {
        float lowStep = WaveformEnvelope.shape(0.3f) - WaveformEnvelope.shape(0.1f);
        float highStep = WaveformEnvelope.shape(0.9f) - WaveformEnvelope.shape(0.7f);
        assertTrue(highStep < lowStep);
    }

    @Test
    public void speechLevelTargetsBeatTheOldLinearMap() {
        int centre = WaveformEnvelope.BAR_COUNT / 2;
        for (int t = 0; t < 40; t++) {
            float target = WaveformEnvelope.target(0.25f, centre,
                    WaveformEnvelope.BAR_COUNT, t * 0.1f);
            assertTrue(target > 0.4f);
            assertTrue(target <= 1f + EPSILON);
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
    public void theSilentBarHeightIsTheWidthRuleAtTheBubblesGeometries() {
        // The pill's strip is 56x24 and the card's 28x18: the bar
        // width derived from the strip width (unit = w / (9 + 8 *
        // 0.65)) is small, so the 1.15x width rule is the minimum
        // and the V6R height cap never binds there.
        float pillBarWidth = 56f / (9 + 8 * 0.65f);
        assertEquals(pillBarWidth * 1.15f,
                WaveformEnvelope.minBarHeight(pillBarWidth, 24f), EPSILON);
        float cardBarWidth = 28f / (9 + 8 * 0.65f);
        assertEquals(cardBarWidth * 1.15f,
                WaveformEnvelope.minBarHeight(cardBarWidth, 18f), EPSILON);
    }

    @Test
    public void theSilentBarHeightIsCappedOnAWideStrip() {
        // The IME panel's strip is full-width (~330 dp) by 36 dp:
        // bars ~23 dp wide would park the silent height at ~27 dp
        // under the width rule alone, leaving ~6 dp of range under
        // the 0.92 max — the static row of dots Miguel reported.
        // The cap holds the silent height to about a third of the
        // strip, restoring a bubble-like dynamic range.
        float panelBarWidth = 330f / (9 + 8 * 0.65f);
        float min = WaveformEnvelope.minBarHeight(panelBarWidth, 36f);
        assertTrue(min < panelBarWidth * 1.15f);
        assertEquals(36f * 0.34f, min, EPSILON);
        float range = 36f * 0.92f - min;
        assertTrue(range > 20f);
    }

    @Test
    public void aZeroStepLeavesTheBarUntouched() {
        assertEquals(0.3f, WaveformEnvelope.advance(0.3f, 1f, 0f), EPSILON);
        assertEquals(0.3f, WaveformEnvelope.advance(0.3f, 1f, -1f), EPSILON);
    }
}
