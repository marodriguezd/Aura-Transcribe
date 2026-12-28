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

    /**
     * The overlap splice (F2-P5): the file pump transcribes chunks
     * that overlap by a couple of seconds, so the head of `next`
     * re-hears the tail of `previous`. This finds the largest
     * suffix/prefix word match between the two transcripts — at most
     * [maxOverlapWords] words, at least [MIN_SPLICE_WORDS] — and
     * returns `next` without its duplicated prefix, so the joined
     * text carries the overlapped zone exactly once. Words compare
     * normalised (lowercased, edge punctuation stripped: the form
     * the ASR's own output makes comparable), but the kept text is
     * `next`'s original, byte for byte past the cut.
     *
     * The splice FAILS OPEN: with no match of at least two words it
     * returns `next` intact and the caller joins with a space,
     * exactly as [joinTranscripts] always did — splicing can drop a
     * duplicated zone, never unique text. The declared limit (plan
     * R6): a repetition the speaker really said twice, identical and
     * exactly astride the boundary, is indistinguishable from an
     * overlap duplicate even to a human reader; the short overlap
     * and the two-word floor keep that corner narrow, and a
     * repetition that lives past `next`'s prefix is never touched.
     */
    @JvmStatic
    fun spliceOverlap(previous: String?, next: String?, maxOverlapWords: Int): String {
        val nextText = next ?: return ""
        if (previous.isNullOrEmpty() || maxOverlapWords < MIN_SPLICE_WORDS) return nextText
        val prevWords = wordSpans(previous)
        val nextWords = wordSpans(nextText)
        if (prevWords.isEmpty() || nextWords.isEmpty()) return nextText
        val maxK = minOf(maxOverlapWords, prevWords.size, nextWords.size)
        for (k in maxK downTo MIN_SPLICE_WORDS) {
            if (isSpliceMatch(prevWords, nextWords, k)) {
                return nextText.substring(nextWords[k - 1].end).trimStart { it <= ' ' }
            }
        }
        return nextText
    }

    /**
     * Streaming counterpart of [resample] with identical arithmetic:
     * output sample `j` is the linear interpolation of the source at
     * `j * fromRate/toRate`, over the whole stream. It exists for
     * the file pump (F2-P5), which must accumulate the PCM already
     * resampled to the engine's 16 kHz — the silence analysis and
     * the overlap need the continuous signal at that rate — while
     * the decoder hands over small buffers at the source rate;
     * running the block [resample] per decoder buffer would reset
     * the interpolation phase (and truncate a fractional output) at
     * every buffer. Here the phase is global: an output is emitted
     * only once both source samples it interpolates have arrived,
     * and [flush] closes the stream with the same tail rule and the
     * same total count `(received / ratio)` as the block version, so
     * feeding a whole file through this class in any piece sizes
     * yields exactly `resample(wholeFile)`. Source samples are
     * dropped once no future output can read them, so the retained
     * input stays a few buffers deep however long the stream runs.
     */
    class StreamResampler(fromRate: Int, toRate: Int) {
        private val valid = fromRate > 0 && toRate > 0
        private val ratio = if (valid) fromRate.toDouble() / toRate else 1.0

        // Source samples not yet consumed, pending[0] being the
        // sample with absolute stream index pendingBase.
        private var pending = FloatArray(8192)
        private var pendingBase = 0L
        private var pendingLen = 0
        private var received = 0L
        private var nextOut = 0L

        /** Appends `input[0, length)` and returns the outputs that
         *  became decidable (possibly none). */
        fun append(input: FloatArray, length: Int): FloatArray {
            if (!valid) return FloatArray(0)
            val usable = minOf(length, input.size)
            if (usable <= 0) return FloatArray(0)
            ensurePendingCapacity(pendingLen + usable)
            System.arraycopy(input, 0, pending, pendingLen, usable)
            pendingLen += usable
            received += usable
            return emit(endOfStream = false)
        }

        /** Closes the stream and returns the remaining outputs. */
        fun flush(): FloatArray {
            if (!valid) return FloatArray(0)
            return emit(endOfStream = true)
        }

        private fun emit(endOfStream: Boolean): FloatArray {
            var out = FloatArray(1024)
            var outLen = 0
            val totalOut = if (endOfStream) (received / ratio).toInt().toLong() else Long.MAX_VALUE
            while (nextOut < totalOut) {
                val srcIndex = nextOut * ratio
                val idx = srcIndex.toInt()
                // While the stream is open, an output whose second
                // interpolation sample has not arrived yet must wait:
                // at flush that same position takes the block
                // version's hold-the-last-sample branch instead.
                if (!endOfStream && idx + 1 >= received) break
                val frac = srcIndex - idx
                val first = sampleAt(idx)
                val value = if (idx + 1 < received) {
                    (first * (1.0 - frac) + sampleAt(idx + 1) * frac).toFloat()
                } else {
                    first
                }
                if (outLen == out.size) out = out.copyOf(out.size * 2)
                out[outLen++] = value
                nextOut++
            }
            dropConsumed()
            return out.copyOf(outLen)
        }

        private fun sampleAt(absoluteIndex: Int): Float =
            pending[(absoluteIndex - pendingBase).toInt()]

        /** Drops source samples no future output can read: outputs
         *  are non-decreasing in their source index, so everything
         *  before the next output's floor is dead. */
        private fun dropConsumed() {
            val keepFrom = (nextOut * ratio).toInt().toLong()
            val drop = keepFrom - pendingBase
            if (drop <= 0) return
            val n = minOf(drop, pendingLen.toLong()).toInt()
            System.arraycopy(pending, n, pending, 0, pendingLen - n)
            pendingLen -= n
            pendingBase += n
        }

        private fun ensurePendingCapacity(needed: Int) {
            if (needed <= pending.size) return
            var size = pending.size
            while (size < needed) size *= 2
            pending = pending.copyOf(size)
        }
    }

    /** The shortest overlap worth splicing: a single shared word is
     *  as likely a coincidence (or a real repetition) as a duplicate. */
    private const val MIN_SPLICE_WORDS = 2

    /** One whitespace-delimited token of a transcript: the char
     *  offset just past it in the raw text, and its normalised form. */
    private class WordSpan(val end: Int, val normalized: String)

    private fun wordSpans(text: String): List<WordSpan> {
        val spans = ArrayList<WordSpan>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i] <= ' ') i++
            if (i >= text.length) break
            var j = i
            while (j < text.length && text[j] > ' ') j++
            spans.add(WordSpan(j, normalizeWord(text.substring(i, j))))
            i = j
        }
        return spans
    }

    /** Lowercased with edge punctuation stripped — a token made only
     *  of punctuation normalises to empty and can never match. */
    private fun normalizeWord(word: String): String =
        word.trim { !it.isLetterOrDigit() }.lowercase(Locale.ROOT)

    private fun isSpliceMatch(
        prevWords: List<WordSpan>,
        nextWords: List<WordSpan>,
        k: Int
    ): Boolean {
        val offset = prevWords.size - k
        for (j in 0 until k) {
            val expected = prevWords[offset + j].normalized
            if (expected.isEmpty() || expected != nextWords[j].normalized) return false
        }
        return true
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
