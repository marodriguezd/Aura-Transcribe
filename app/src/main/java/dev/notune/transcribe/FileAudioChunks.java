package dev.notune.transcribe;

import java.util.List;

final class FileAudioChunks {
    private FileAudioChunks() {
    }

    static float[] resample(float[] input, int length, int fromRate, int toRate) {
        if (input == null || length <= 0 || fromRate <= 0 || toRate <= 0) {
            return new float[0];
        }

        int usable = Math.min(length, input.length);
        if (usable <= 0) return new float[0];

        double ratio = (double) fromRate / toRate;
        int outputLength = (int) (usable / ratio);
        if (outputLength <= 0) return new float[0];
        float[] output = new float[outputLength];
        for (int i = 0; i < outputLength; i++) {
            double srcIndex = i * ratio;
            int idx = (int) srcIndex;
            double frac = srcIndex - idx;

            if (idx + 1 < usable) {
                output[i] = (float) (input[idx] * (1.0 - frac) + input[idx + 1] * frac);
            } else if (idx < usable) {
                output[i] = input[idx];
            }
        }
        return output;
    }

    static boolean exceedsDurationCap(long sourceFrames, int sampleRate, int maxSeconds) {
        if (sourceFrames <= 0 || sampleRate <= 0 || maxSeconds <= 0) return false;
        return (double) sourceFrames / sampleRate > maxSeconds;
    }

    static String joinTranscripts(List<String> parts) {
        if (parts == null || parts.isEmpty()) return "";
        StringBuilder joined = new StringBuilder();
        for (String part : parts) {
            if (part == null) continue;
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            if (joined.length() > 0) joined.append(' ');
            joined.append(trimmed);
        }
        return joined.toString();
    }
}
