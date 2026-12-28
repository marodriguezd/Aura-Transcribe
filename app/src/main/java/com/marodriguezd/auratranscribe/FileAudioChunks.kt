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
