package dev.notune.transcribe;

final class SubtitleAudioLoop {
    private SubtitleAudioLoop() {
    }

    static boolean mayReleaseRecord(Thread audioThread) {
        return audioThread == null || !audioThread.isAlive();
    }

    static void toNormalizedFloats(short[] samples, int count, float[] out) {
        final float invScale = 1.0f / 32768.0f;
        for (int i = 0; i < count; i++) {
            out[i] = samples[i] * invScale;
        }
    }
}
