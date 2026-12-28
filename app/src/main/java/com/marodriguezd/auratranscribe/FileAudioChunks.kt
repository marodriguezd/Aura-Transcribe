package com.marodriguezd.auratranscribe

import java.util.Locale

object FileAudioChunks {

    /**
     * The energy window of [findQuietestSplit]: 1 600 samples = 100 ms
     * of the 16 kHz stream the engine consumes (the Rust original's
     * `WIN`). Exposed so callers measuring window energies (the file
     * pump's noise-floor check) use the same window.
     */
    const val QUIETEST_WINDOW_SAMPLES = 1600

    /**
     * Faithful port of `audio::find_quietest_split` (`src/audio.rs`)
     * over the 16 kHz PCM: scans `[from, to)` with a 100 ms energy
     * window ([QUIETEST_WINDOW_SAMPLES]) stepped by half a window
     * (50 ms) and returns the CENTRE of the quietest window. When the
     * window does not fit in `[from, to)` it returns `to`, exactly
     * like the original. Ties keep the earliest window (the scan only
     * replaces the best on a strictly lower energy). `from`/`to` must
     * be valid indices into `samples`, as in the Rust original.
     *
     * The port exists because the original lives behind the JNI in
     * the engine's own splitting path; the file surface owns its PCM
     * in Java and needs the same "cut on silence, not on a counter"
     * rule for its own chunk plan (F2-P5). The sliding energy is
     * accumulated in double from per-segment float sums of squares,
     * mirroring the original's f32 sums widened to f64.
     */
    @JvmStatic
    fun findQuietestSplit(samples: FloatArray, from: Int, to: Int): Int {
        val win = QUIETEST_WINDOW_SAMPLES
        if (from + win > to) return to

        var energy = sumSquares(samples, from, from + win)
        var bestPos = to
        var bestEnergy = Double.MAX_VALUE
        var i = from
        while (i + win <= to) {
            if (energy < bestEnergy) {
                bestEnergy = energy
                bestPos = i + win / 2
            }
            val step = win / 2
            if (i + win + step > to) break
            val leaving = sumSquares(samples, i, i + step)
            val entering = sumSquares(samples, i + win, i + win + step)
            energy -= leaving
            energy += entering
            if (energy < 0.0) energy = 0.0
            i += step
        }
        return bestPos
    }

    /** Sum of squares over `samples[from, until)`, accumulated in
     *  float (the Rust `fast_sum_squares` return type) and widened. */
    private fun sumSquares(samples: FloatArray, from: Int, until: Int): Double {
        var total = 0f
        for (j in from until until) {
            val s = samples[j]
            total += s * s
        }
        return total.toDouble()
    }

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
