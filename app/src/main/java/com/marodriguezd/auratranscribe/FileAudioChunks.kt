package com.marodriguezd.auratranscribe

object FileAudioChunks {

    @JvmStatic
    fun resample(input: FloatArray?, length: Int, fromRate: Int, toRate: Int): FloatArray {
        if (input == null || length <= 0 || fromRate <= 0 || toRate <= 0) return FloatArray(0)

        val usable = minOf(length, input.size)
        if (usable <= 0) return FloatArray(0)

        val ratio = fromRate.toDouble() / toRate
        val outputLength = (usable / ratio).toInt()
        if (outputLength <= 0) return FloatArray(0)
        val output = FloatArray(outputLength)
        for (i in 0 until outputLength) {
            val srcIndex = i * ratio
            val idx = srcIndex.toInt()
            val frac = srcIndex - idx

            if (idx + 1 < usable) {
                output[i] = (input[idx] * (1.0 - frac) + input[idx + 1] * frac).toFloat()
            } else if (idx < usable) {
                output[i] = input[idx]
            }
        }
        return output
    }

    @JvmStatic
    fun exceedsDurationCap(sourceFrames: Long, sampleRate: Int, maxSeconds: Int): Boolean {
        if (sourceFrames <= 0 || sampleRate <= 0 || maxSeconds <= 0) return false
        return sourceFrames.toDouble() / sampleRate > maxSeconds
    }

    @JvmStatic
    fun joinTranscripts(parts: List<String?>?): String {
        if (parts.isNullOrEmpty()) return ""
        val joined = StringBuilder()
        for (part in parts) {
            if (part == null) continue
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            if (joined.isNotEmpty()) joined.append(' ')
            joined.append(trimmed)
        }
        return joined.toString()
    }
}
