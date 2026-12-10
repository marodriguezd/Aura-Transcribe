package com.marodriguezd.auratranscribe;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Encodes mono float PCM (the decode pipeline's native format) as a
 * 16-bit PCM WAV byte array — the smallest common denominator every
 * cloud transcription API accepts. Pure and allocation-exact: the
 * output is {@code 44 + 2 * samples} bytes.
 */
final class WavEncoder {
    private WavEncoder() {
    }

    static byte[] encode(float[] samples, int sampleRate) {
        if (samples == null || sampleRate <= 0) return new byte[0];
        int dataBytes = samples.length * 2;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataBytes)
                .order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(new byte[] {'R', 'I', 'F', 'F'});
        buffer.putInt(36 + dataBytes);
        buffer.put(new byte[] {'W', 'A', 'V', 'E'});
        buffer.put(new byte[] {'f', 'm', 't', ' '});
        buffer.putInt(16); // PCM fmt chunk size
        buffer.putShort((short) 1); // PCM
        buffer.putShort((short) 1); // mono
        buffer.putInt(sampleRate);
        buffer.putInt(sampleRate * 2); // byte rate: 16-bit mono
        buffer.putShort((short) 2); // block align
        buffer.putShort((short) 16); // bits per sample
        buffer.put(new byte[] {'d', 'a', 't', 'a'});
        buffer.putInt(dataBytes);
        for (float sample : samples) {
            float clamped = Math.max(-1f, Math.min(1f, sample));
            buffer.putShort((short) Math.round(clamped * 32767f));
        }
        return buffer.array();
    }
}
