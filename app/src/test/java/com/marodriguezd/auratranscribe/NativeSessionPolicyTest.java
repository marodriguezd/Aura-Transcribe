package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeSessionPolicyTest {

    private static boolean cancels(String status, boolean recording, boolean pending) {
        return NativeSessionPolicy.shouldCancelOnTerminalError(status, recording, pending);
    }

    @Test
    public void anOwningSurfaceCancelsOnATerminalError() {
        assertTrue(cancels("Error: failed to open microphone: busy", true, false));
        assertTrue(cancels("Error: Model failed to load", false, true));
        assertTrue(cancels("Error: no microphone available. Check permissions.", true, true));
        assertTrue(cancels("Error loading model.gguf: corrupt — using built-in model", true, false));
    }

    @Test
    public void anIdleSurfaceNeverCancelsSomebodyElsesSession() {
        assertFalse(cancels("Error: model load failed unexpectedly", false, false));
        assertFalse(cancels("Error: anything at all", false, false));
    }

    @Test
    public void nonErrorStatusesNeverCancel() {
        String[] statuses = {
                "Ready", "Listening...", "Transcribing...", "Processing...",
                "Waiting for model...", "Loading model...", "Checking assets...",
                "Canceled", "", null
        };
        for (String status : statuses) {
            assertFalse(String.valueOf(status), cancels(status, true, true));
        }
        assertFalse(cancels("error: lowercase is not terminal", true, true));
    }

    @Test
    public void aRepeatedErrorIsIdempotentOnceTheSurfaceClearedItsFlags() {
        assertTrue(cancels("Error: transcription failed unexpectedly", true, false));
        assertFalse(cancels("Error: transcription failed unexpectedly", false, false));
    }
}
