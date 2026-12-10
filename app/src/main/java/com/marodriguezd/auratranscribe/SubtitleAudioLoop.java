package com.marodriguezd.auratranscribe;

final class SubtitleAudioLoop {
    private SubtitleAudioLoop() {
    }

    static boolean mayReleaseRecord(Thread audioThread) {
        return audioThread == null || !audioThread.isAlive();
    }

    static int nextGeneration(int generation) {
        return generation + 1;
    }

    /**
     * The audio loop continues only while its own session generation is
     * still the current one: stopping a session bumps the generation, so
     * a loop from the previous session exits even when a new session has
     * already flipped the recording flag back on.
     */
    static boolean shouldContinue(boolean isRecording, int loopGeneration, int currentGeneration) {
        return isRecording && loopGeneration == currentGeneration;
    }

    static void toNormalizedFloats(short[] samples, int count, float[] out) {
        final float invScale = 1.0f / 32768.0f;
        for (int i = 0; i < count; i++) out[i] = samples[i] * invScale;
    }
}
