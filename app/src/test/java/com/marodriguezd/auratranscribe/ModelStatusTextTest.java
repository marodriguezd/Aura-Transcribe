package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ModelStatusTextTest {

    @Test
    public void plainReadyIsReady() {
        assertEquals(ModelStatusText.Kind.READY, ModelStatusText.classify("Ready"));
    }

    @Test
    public void readyNotesAreReady() {
        assertEquals(ModelStatusText.Kind.READY,
                ModelStatusText.classify("Ready (this model can't translate)"));
        assertEquals(ModelStatusText.Kind.READY,
                ModelStatusText.classify(
                        "Ready (note: Whisper Turbo translates poorly; use another Whisper)"));
    }

    @Test
    public void loadingStatesAreLoading() {
        assertEquals(ModelStatusText.Kind.LOADING,
                ModelStatusText.classify(
                        "Loading model nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf..."));
        assertEquals(ModelStatusText.Kind.LOADING,
                ModelStatusText.classify("Waiting for model..."));
    }

    @Test
    public void engineErrorsAreProblems() {
        assertEquals(ModelStatusText.Kind.PROBLEM,
                ModelStatusText.classify("Error: no model installed"));
        assertEquals(ModelStatusText.Kind.PROBLEM,
                ModelStatusText.classify("Error loading x.gguf: Asset error: asset not found:"
                        + " builtin-model (Java exception was thrown)"));
    }

    @Test
    public void sessionStatesAreNotModelStates() {
        // "Transcribing..." and "Canceled" are dictation-session states,
        // not model-load states: surfaces that receive them map them to
        // their own localised lines BEFORE consulting this classifier,
        // whose PROBLEM verdict would otherwise mislabel live work as a
        // model failure.
        assertEquals(ModelStatusText.Kind.PROBLEM,
                ModelStatusText.classify("Transcribing..."));
        assertEquals(ModelStatusText.Kind.PROBLEM,
                ModelStatusText.classify("Canceled"));
    }

    @Test
    public void unrecognisedAndMissingAreProblems() {
        assertEquals(ModelStatusText.Kind.PROBLEM,
                ModelStatusText.classify("some raw engine sentence"));
        assertEquals(ModelStatusText.Kind.PROBLEM, ModelStatusText.classify(""));
        assertEquals(ModelStatusText.Kind.PROBLEM, ModelStatusText.classify(null));
    }
}
