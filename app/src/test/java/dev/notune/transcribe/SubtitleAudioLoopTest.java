package dev.notune.transcribe;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SubtitleAudioLoopTest {

    @Test
    public void onlyADeadOrAbsentOwningLoopLetsTeardownReleaseTheRecord() throws Exception {
        assertTrue(SubtitleAudioLoop.mayReleaseRecord(null));
        assertTrue(SubtitleAudioLoop.mayReleaseRecord(new Thread()));

        CountDownLatch parked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread audioThread = new Thread(() -> {
            parked.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        audioThread.start();
        assertTrue(parked.await(2, TimeUnit.SECONDS));
        try {
            assertFalse(SubtitleAudioLoop.mayReleaseRecord(audioThread));
        } finally {
            release.countDown();
            audioThread.join(2000);
        }
        assertTrue(SubtitleAudioLoop.mayReleaseRecord(audioThread));
    }

    @Test
    public void conversionScalesOnlyTheValidRegionAndRewritesReusedBuffers() {
        short[] samples = {0, 32767, (short) -32768, 16384, 12345};
        float[] out = {-1f, -1f, -1f, -1f, -1f};
        SubtitleAudioLoop.toNormalizedFloats(samples, 3, out);
        assertEquals(0f, out[0], 0f);
        assertEquals(32767f / 32768f, out[1], 0.0001f);
        assertEquals(-1f, out[2], 0f);
        assertEquals(-1f, out[3], 0f);
        assertEquals(-1f, out[4], 0f);

        short[] four = {16384, 16384, 16384, 16384};
        float[] reused = new float[4];
        SubtitleAudioLoop.toNormalizedFloats(four, 4, reused);
        assertEquals(0.5f, reused[3], 0f);
        four[0] = 0;
        four[1] = 0;
        SubtitleAudioLoop.toNormalizedFloats(four, 2, reused);
        assertEquals(0f, reused[0], 0f);
        assertEquals(0f, reused[1], 0f);
        assertEquals(0.5f, reused[2], 0f);
    }
}
