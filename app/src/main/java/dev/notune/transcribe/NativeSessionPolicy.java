package dev.notune.transcribe;

final class NativeSessionPolicy {
    private NativeSessionPolicy() {
    }

    static boolean shouldCancelOnTerminalError(String status, boolean recording,
            boolean resultPending) {
        if (status == null || !status.startsWith("Error")) {
            return false;
        }
        return recording || resultPending;
    }
}
