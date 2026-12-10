package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

public class FileAudioChunksTest {

    private static final int TARGET_RATE = 16000;

    private static float[] resample(float[] input, int length, int fromRate) {
        return FileAudioChunks.resample(input, length, fromRate, TARGET_RATE);
    }

    @Test
    public void resampleNeverReadsPastTheValidRegion() {
        float[] reused = new float[] { 1f, 1f, 1f, 1f, 9f, 9f, 9f, 9f };
        float[] down = resample(reused, 4, 32000);
        assertEquals(2, down.length);
        for (float sample : down) assertEquals(1f, sample, 0.0001f);

        float[] half = new float[] { 0.5f, 0.5f, 0.5f, 0.5f, 9f, 9f, 9f, 9f };
        float[] up = resample(half, 4, 8000);
        assertEquals(8, up.length);
        for (float sample : up) assertEquals(0.5f, sample, 0.0001f);
    }

    @Test
    public void resampleScalesTheSampleCountWithTheRateRatio() {
        float[] input = new float[1600];
        for (int i = 0; i < input.length; i++) input[i] = (float) Math.sin(i * 0.05);
        assertEquals(800, resample(input, input.length, 32000).length);

        float[] voiceNote = new float[800];
        Arrays.fill(voiceNote, 0.25f);
        float[] upsampled = resample(voiceNote, voiceNote.length, 8000);
        assertEquals(1600, upsampled.length);
        for (float sample : upsampled) assertEquals(0.25f, sample, 0.0001f);
    }

    @Test
    public void resampleIsAnIdentityCopyWhenTheRatesMatch() {
        float[] input = new float[] { 0.1f, 0.2f, 0.3f, 0.4f };
        float[] out = resample(input, input.length, TARGET_RATE);
        assertEquals(input.length, out.length);
        assertArrayEquals(input, out, 0.0001f);
        assertNotSame(input, out);
        input[0] = 0.9f;
        assertEquals(0.1f, out[0], 0.0001f);
    }

    @Test
    public void resampleDegradesToAnEmptyChunkInsteadOfThrowing() {
        assertArrayEquals(new float[0], FileAudioChunks.resample(null, 10, 48000, TARGET_RATE), 0f);
        assertArrayEquals(new float[0], FileAudioChunks.resample(new float[10], 0, 48000, TARGET_RATE), 0f);
        assertArrayEquals(new float[0], FileAudioChunks.resample(new float[10], 10, 0, TARGET_RATE), 0f);
        assertArrayEquals(new float[0], FileAudioChunks.resample(new float[10], 10, 48000, 0), 0f);
        assertArrayEquals(new float[0], FileAudioChunks.resample(new float[0], 0, 48000, TARGET_RATE), 0f);
        assertArrayEquals(new float[0], resample(new float[] { 0.5f }, 1, 44100), 0f);
    }

    @Test
    public void resampleClampsAnOversizedLengthToTheBackingArray() {
        float[] out = resample(new float[] { 0.5f, 0.5f }, 1000, TARGET_RATE);
        assertEquals(2, out.length);
    }

    @Test
    public void resampleTruncatesToWholeSamplesForNonIntegerRatios() {
        for (int rate : new int[] { 44100, 48000, 32000, 11025 }) {
            float[] input = new float[rate / 10];
            float[] out = resample(input, input.length, rate);
            assertEquals(rate + " Hz",
                    (int) Math.floor(input.length * (double) TARGET_RATE / rate), out.length);
        }
    }

    @Test
    public void resampleOutputIsAlwaysFinite() {
        float[] input = new float[48000];
        for (int i = 0; i < input.length; i++) input[i] = (float) Math.sin(i * 0.01);
        float[] out = resample(input, input.length, 44100);
        assertTrue(out.length > 0);
        for (float sample : out) assertTrue(Float.isFinite(sample));
    }

    @Test
    public void theDurationCapAcceptsUpToAndIncludingTheLimit() {
        assertFalse(FileAudioChunks.exceedsDurationCap(0, 16000, 1800));
        assertFalse(FileAudioChunks.exceedsDurationCap(16_000L * 1800, 16000, 1800));
        assertFalse(FileAudioChunks.exceedsDurationCap(16_000L * 1799, 16000, 1800));
        assertTrue(FileAudioChunks.exceedsDurationCap(16_000L * 1800 + 1, 16000, 1800));
    }

    @Test
    public void theDurationCapIsMeasuredInTimeNotFrames() {
        assertFalse(FileAudioChunks.exceedsDurationCap(8_000L * 1800, 8000, 1800));
        assertTrue(FileAudioChunks.exceedsDurationCap(8_000L * 1800 + 1, 8000, 1800));
        assertTrue(FileAudioChunks.exceedsDurationCap(96_000L * 1800 + 1, 96000, 1800));
    }

    @Test
    public void theDurationCapIgnoresNonsensicalArguments() {
        assertFalse(FileAudioChunks.exceedsDurationCap(1L, 0, 1800));
        assertFalse(FileAudioChunks.exceedsDurationCap(1L, -16000, 1800));
        assertFalse(FileAudioChunks.exceedsDurationCap(1L, 16000, 0));
        assertFalse(FileAudioChunks.exceedsDurationCap(-1L, 16000, 1800));
    }

    @Test
    public void joinTranscriptsSeparatesAndTrimsChunks() {
        assertEquals("hello there general kenobi",
                FileAudioChunks.joinTranscripts(Arrays.asList("hello there", " general kenobi ")));
        assertEquals("first second",
                FileAudioChunks.joinTranscripts(Arrays.asList("first", "", "   ", "second")));
        assertEquals("padded Tabbed",
                FileAudioChunks.joinTranscripts(Arrays.asList("  padded  ", "\tTabbed\n")));
        assertEquals("only one",
                FileAudioChunks.joinTranscripts(Collections.singletonList("  only one ")));
    }

    @Test
    public void joinTranscriptsHandlesEmptyInput() {
        assertEquals("", FileAudioChunks.joinTranscripts(null));
        assertEquals("", FileAudioChunks.joinTranscripts(Collections.emptyList()));
        assertEquals("", FileAudioChunks.joinTranscripts(Arrays.asList(null, "", "  ")));
    }

    @Test
    public void joinTranscriptsKeepsOrderAndNeverAddsStraySpaces() {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < 60; i++) parts.add("chunk" + i);
        parts.add(3, null);
        String joined = FileAudioChunks.joinTranscripts(parts);
        assertTrue(joined.startsWith("chunk0 chunk1"));
        assertTrue(joined.endsWith("chunk59"));
        assertEquals(60, joined.split(" ").length);
        assertEquals(joined, joined.trim());

        assertEquals("alpha omega",
                FileAudioChunks.joinTranscripts(Arrays.asList("alpha", null, "omega")));
    }
}
