package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class WavEncoderTest {

    @Test
    public void headerDescribesThePcmData() {
        byte[] wav = WavEncoder.encode(new float[] {0f, 0.5f, -0.5f, 1f}, 16000);
        assertEquals(44 + 8, wav.length);
        assertEquals("RIFF", new String(wav, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals("WAVE", new String(wav, 8, 4, java.nio.charset.StandardCharsets.US_ASCII));
        ByteBuffer header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(36 + 8, header.getInt(4));
        assertEquals(16000, header.getInt(24));
        assertEquals(32000, header.getInt(28));
        assertEquals(16, header.getShort(34));
        assertEquals(8, header.getInt(40));
    }

    @Test
    public void samplesAreClampedToFullScale() {
        byte[] wav = WavEncoder.encode(new float[] {2f, -2f, 0f}, 16000);
        ByteBuffer data = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(32767, data.getShort(44));
        assertEquals(-32767, data.getShort(46));
        assertEquals(0, data.getShort(48));
    }

    @Test
    public void emptyInputProducesNoBytes() {
        assertEquals(0, WavEncoder.encode(null, 16000).length);
        assertEquals(0, WavEncoder.encode(new float[] {0f}, 0).length);
        // Zero samples still produce a valid header-only WAV.
        assertEquals(44, WavEncoder.encode(new float[0], 16000).length);
    }
}
