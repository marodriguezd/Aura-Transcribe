package com.marodriguezd.auratranscribe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes mono float PCM (the decode pipeline's native format) as a
 * 16-bit PCM WAV byte array — the smallest common denominator every
 * cloud transcription API accepts. Pure and allocation-exact: the
 * output is `44 + 2 * samples` bytes.
 */
object WavEncoder {

    @JvmStatic
    fun encode(samples: FloatArray?, sampleRate: Int): ByteArray {
        if (samples == null || sampleRate <= 0) return ByteArray(0)
        val dataBytes = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()))
        buffer.putInt(36 + dataBytes)
        buffer.put(byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte()))
        buffer.put(byteArrayOf('f'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte(), ' '.code.toByte()))
        buffer.putInt(16) // PCM fmt chunk size
        buffer.putShort(1) // PCM
        buffer.putShort(1) // mono
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2) // byte rate: 16-bit mono
        buffer.putShort(2) // block align
        buffer.putShort(16) // bits per sample
        buffer.put(byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte()))
        buffer.putInt(dataBytes)
        for (sample in samples) {
            val clamped = maxOf(-1f, minOf(1f, sample))
            buffer.putShort(Math.round(clamped * 32767f).toShort())
        }
        return buffer.array()
    }
}
