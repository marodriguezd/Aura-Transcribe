package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RecognitionSessionPolicyTest {

    @Test
    public void onlyTheLatestSessionIsAccepted() {
        RecognitionSessionPolicy policy = new RecognitionSessionPolicy();
        int first = policy.begin();
        assertTrue(policy.accepts(first));
        int second = policy.begin();
        assertFalse(policy.accepts(first));
        assertTrue(policy.accepts(second));
        assertTrue(second > first);
    }

    @Test
    public void cancellingInvalidatesTheInFlightSession() {
        RecognitionSessionPolicy policy = new RecognitionSessionPolicy();
        int inFlight = policy.begin();
        int cancelled = policy.cancel();
        assertFalse(policy.accepts(inFlight));
        assertEquals(inFlight + 1, cancelled);
        assertTrue(policy.accepts(cancelled));
    }

    @Test
    public void aFreshPolicyRejectsEverySessionId() {
        RecognitionSessionPolicy policy = new RecognitionSessionPolicy();
        assertFalse(policy.accepts(0));
        assertFalse(policy.accepts(1));
    }

    @Test
    public void blankPartialsAreRejected() {
        assertFalse(RecognitionSessionPolicy.isUsablePartial(null));
        assertFalse(RecognitionSessionPolicy.isUsablePartial(""));
        assertFalse(RecognitionSessionPolicy.isUsablePartial("   \t\n"));
        assertTrue(RecognitionSessionPolicy.isUsablePartial(" hola "));
    }

    @Test
    public void refinedTextWinsOnlyWhenNonBlank() {
        assertEquals("raw", RecognitionSessionPolicy.preferredText(null, "raw"));
        assertEquals("raw", RecognitionSessionPolicy.preferredText("  ", "raw"));
        assertEquals(" refined ", RecognitionSessionPolicy.preferredText(" refined ", "raw"));
        assertEquals(null, RecognitionSessionPolicy.preferredText(null, null));
    }
}
