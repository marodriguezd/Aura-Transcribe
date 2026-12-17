package com.marodriguezd.auratranscribe

internal object SubtitleAudioLoop {

    @JvmStatic
    fun mayReleaseRecord(audioThread: Thread?): Boolean {
        return audioThread == null || !audioThread.isAlive
    }

    @JvmStatic
    fun nextGeneration(generation: Int): Int = generation + 1

    /**
     * The audio loop continues only while its own session generation is
     * still the current one: stopping a session bumps the generation, so
     * a loop from the previous session exits even when a new session has
     * already flipped the recording flag back on.
     */
    @JvmStatic
    fun shouldContinue(isRecording: Boolean, loopGeneration: Int, currentGeneration: Int): Boolean {
        return isRecording && loopGeneration == currentGeneration
    }

    @JvmStatic
    fun toNormalizedFloats(samples: ShortArray, count: Int, out: FloatArray) {
        val invScale = 1.0f / 32768.0f
        for (i in 0 until count) out[i] = samples[i] * invScale
    }
}
