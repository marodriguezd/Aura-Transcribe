package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelSurfaceRecommendationTest {

    @Test
    public void theTwoSurfacePicksAreTheChooserModels() {
        // The same two models the first-run chooser offers, with the
        // roles its labels state: the Nano for the bubble, Nemotron
        // for the IME / live dictation.
        assertEquals(ModelLanguageGrades.COHERE,
                ModelSurfaceRecommendation.BUBBLE_MODEL_KEY);
        assertEquals(ModelLanguageGrades.NEMOTRON,
                ModelSurfaceRecommendation.KEYBOARD_MODEL_KEY);
    }

    @Test
    public void surfaceForKeyMapsOnlyTheTwoPicks() {
        assertEquals(ModelSurfaceRecommendation.Surface.BUBBLE,
                ModelSurfaceRecommendation.surfaceForKey(
                        ModelLanguageGrades.COHERE));
        assertEquals(ModelSurfaceRecommendation.Surface.KEYBOARD,
                ModelSurfaceRecommendation.surfaceForKey(
                        ModelLanguageGrades.NEMOTRON));
        // Parakeet lost its surface role to the Nano in the 1.3.10
        // migration; it is a plain catalog model now.
        assertNull(ModelSurfaceRecommendation.surfaceForKey(
                ModelLanguageGrades.PARAKEET_V3));
        assertNull(ModelSurfaceRecommendation.surfaceForKey(
                ModelLanguageGrades.WHISPER_TURBO));
        assertNull(ModelSurfaceRecommendation.surfaceForKey(
                ModelLanguageGrades.CANARY_180M));
        assertNull(ModelSurfaceRecommendation.surfaceForKey(
                ModelLanguageGrades.PARAKEET_110M));
        assertNull(ModelSurfaceRecommendation.surfaceForKey(null));
        assertNull(ModelSurfaceRecommendation.surfaceForKey("nope"));
    }

    @Test
    public void keyForSurfaceRoundTrips() {
        for (ModelSurfaceRecommendation.Surface surface
                : ModelSurfaceRecommendation.Surface.values()) {
            assertEquals(surface, ModelSurfaceRecommendation.surfaceForKey(
                    ModelSurfaceRecommendation.keyForSurface(surface)));
        }
        assertNull(ModelSurfaceRecommendation.keyForSurface(null));
    }

    @Test
    public void fileNameResolvesTheFirstRunDownloads() {
        assertEquals(ModelLanguageGrades.COHERE,
                ModelSurfaceRecommendation.keyForFileName(
                        "cohere-transcribe-2-nano-q8_0.gguf"));
        assertEquals(ModelLanguageGrades.NEMOTRON,
                ModelSurfaceRecommendation.keyForFileName(
                        "nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf"));
    }

    @Test
    public void fileNameResolvesOtherQuantsAndCasesOfTheSameModels() {
        // A hand-imported Nemotron with a different quantisation is
        // still the keyboard pick (this is Miguel's active file).
        assertEquals(ModelLanguageGrades.NEMOTRON,
                ModelSurfaceRecommendation.keyForFileName(
                        "nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf"));
        assertEquals(ModelLanguageGrades.NEMOTRON,
                ModelSurfaceRecommendation.keyForFileName(
                        "Nemotron-3.5-ASR-Streaming-0.6B-Q4_K_M.gguf"));
        assertEquals(ModelLanguageGrades.COHERE,
                ModelSurfaceRecommendation.keyForFileName(
                        "Cohere-Transcribe-2-Nano-Q8_0.gguf"));
        assertEquals(ModelLanguageGrades.COHERE,
                ModelSurfaceRecommendation.keyForFileName(
                        "cohere-transcribe-2-nano-q4_k.gguf"));
    }

    @Test
    public void fileNameLeavesOtherModelsUnresolved() {
        // Parakeet 110M is not the bubble pick, and neither is the
        // v3 since the Nano took the role; no other catalog model
        // has a surface role.
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "parakeet-tdt_ctc-110m-Q8_0.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "parakeet-tdt-0.6b-v3-Q4_K_M.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "Parakeet-TDT-0.6B-V3-Q8_0.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "whisper-large-v3-turbo-Q8_0.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "canary-180m-flash-Q8_0.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(
                "my-own-model.gguf"));
        assertNull(ModelSurfaceRecommendation.keyForFileName(""));
        assertNull(ModelSurfaceRecommendation.keyForFileName(null));
    }

    @Test
    public void badgesCombineSurfaceAndDevicePick() {
        assertEquals(
                EnumSet.of(ModelSurfaceRecommendation.Badge.FOR_BUBBLE),
                ModelSurfaceRecommendation.badgesFor(
                        ModelLanguageGrades.COHERE,
                        ModelLanguageGrades.NEMOTRON));
        assertEquals(
                EnumSet.of(ModelSurfaceRecommendation.Badge.FOR_BUBBLE,
                        ModelSurfaceRecommendation.Badge.FOR_DEVICE),
                ModelSurfaceRecommendation.badgesFor(
                        ModelLanguageGrades.COHERE,
                        ModelLanguageGrades.COHERE));
        assertEquals(
                EnumSet.of(ModelSurfaceRecommendation.Badge.FOR_KEYBOARD,
                        ModelSurfaceRecommendation.Badge.FOR_DEVICE),
                ModelSurfaceRecommendation.badgesFor(
                        ModelLanguageGrades.NEMOTRON,
                        ModelLanguageGrades.NEMOTRON));
        assertEquals(
                EnumSet.of(ModelSurfaceRecommendation.Badge.FOR_KEYBOARD),
                ModelSurfaceRecommendation.badgesFor(
                        ModelLanguageGrades.NEMOTRON,
                        ModelLanguageGrades.COHERE));
    }

    @Test
    public void badgesForNonSurfaceModelsAndUnknownKeys() {
        // A non-surface model can still be the device pick in the
        // abstract rule, but never carries a surface badge.
        assertEquals(
                EnumSet.of(ModelSurfaceRecommendation.Badge.FOR_DEVICE),
                ModelSurfaceRecommendation.badgesFor(
                        ModelLanguageGrades.WHISPER_TURBO,
                        ModelLanguageGrades.WHISPER_TURBO));
        assertTrue(ModelSurfaceRecommendation.badgesFor(
                ModelLanguageGrades.WHISPER_TURBO,
                ModelLanguageGrades.NEMOTRON).isEmpty());
        assertTrue(ModelSurfaceRecommendation.badgesFor(
                ModelLanguageGrades.NEMOTRON, null).contains(
                ModelSurfaceRecommendation.Badge.FOR_KEYBOARD));
        assertTrue(ModelSurfaceRecommendation.badgesFor(
                null, ModelLanguageGrades.NEMOTRON).isEmpty());
    }
}
