package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.models.ModelCardPresentation
import com.marodriguezd.auratranscribe.ui.models.ModelCardState
import com.marodriguezd.auratranscribe.ui.models.ModelRingInput
import com.marodriguezd.auratranscribe.ui.models.ModelRingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The written rule of DV-6.6 · P1, pinned: **the arc shows
 * state/progress; the size is always a number.** The arc fraction
 * is a pure function of the card's state and its progress reading —
 * the policy takes no size input, and these tests prove the two
 * halves of the rule: the same state reads the same arc whatever
 * the size, and the size label is the centre text in every state.
 */
class ModelRingPolicyTest {

    @Test
    fun arcFractionPerState() {
        assertEquals(0f, ModelRingPolicy.arcFraction(ModelRingInput.Available)!!, 0f)
        assertEquals(1f, ModelRingPolicy.arcFraction(ModelRingInput.Installed)!!, 0f)
        assertEquals(0f, ModelRingPolicy.arcFraction(ModelRingInput.Failed)!!, 0f)
        assertEquals(
            0.5f,
            ModelRingPolicy.arcFraction(ModelRingInput.Partial(0.5f))!!,
            0f,
        )
        assertEquals(
            0.62f,
            ModelRingPolicy.arcFraction(ModelRingInput.Downloading(62))!!,
            0.0001f,
        )
        assertEquals(
            0f,
            ModelRingPolicy.arcFraction(ModelRingInput.Downloading(0))!!,
            0f,
        )
        assertEquals(
            1f,
            ModelRingPolicy.arcFraction(ModelRingInput.Downloading(100))!!,
            0f,
        )
    }

    @Test
    fun statesWithoutAnHonestFractionPaintTheTrackAlone() {
        // An indeterminate download and the verification pass have
        // no fraction to show; inventing one would be a lie with
        // good typography.
        assertNull(ModelRingPolicy.arcFraction(ModelRingInput.Downloading(-1)))
        assertNull(ModelRingPolicy.arcFraction(ModelRingInput.Verifying))
    }

    @Test
    fun fractionsAreClampedToTheCircle() {
        assertEquals(
            1f,
            ModelRingPolicy.arcFraction(ModelRingInput.Downloading(150))!!,
            0f,
        )
        assertEquals(
            1f,
            ModelRingPolicy.arcFraction(ModelRingInput.Partial(1.4f))!!,
            0f,
        )
        assertEquals(
            0f,
            ModelRingPolicy.arcFraction(ModelRingInput.Partial(-0.2f))!!,
            0f,
        )
    }

    @Test
    fun packCompletenessCountsSatisfiedHalves() {
        assertEquals(0f, ModelRingPolicy.packCompleteness(false, false), 0f)
        assertEquals(0.5f, ModelRingPolicy.packCompleteness(true, false), 0f)
        assertEquals(0.5f, ModelRingPolicy.packCompleteness(false, true), 0f)
        assertEquals(1f, ModelRingPolicy.packCompleteness(true, true), 0f)
    }

    @Test
    fun packStateFromCompleteness() {
        assertEquals(
            ModelCardState.INSTALLED,
            ModelRingPolicy.packState(allInstalled = true, completeness = 1f),
        )
        assertEquals(
            ModelCardState.PARTIAL,
            ModelRingPolicy.packState(allInstalled = false, completeness = 0.5f),
        )
        assertEquals(
            ModelCardState.AVAILABLE,
            ModelRingPolicy.packState(allInstalled = false, completeness = 0f),
        )
    }

    @Test
    fun theArcNeverSeesTheSize() {
        // Two cards in the same state with very different sizes
        // read the same arc: the fraction is computed from the
        // state and the progress alone, so a heavier pack cannot
        // buy itself a longer arc.
        for (state in ModelCardState.entries) {
            val light = ModelCardPresentation(
                state = state, completeness = 0.5f, percent = 62,
                sizeLabel = "135 MB",
            )
            val heavy = ModelCardPresentation(
                state = state, completeness = 0.5f, percent = 62,
                sizeLabel = "1.6 GB",
            )
            assertEquals(
                "arc differs by size in state $state",
                light.arcFraction(), heavy.arcFraction(),
            )
        }
    }

    @Test
    fun theSizeIsTheCentreTextInEveryState() {
        // Idle, downloading, verifying, installed, failed: the
        // number at the ring's centre is always the size label —
        // progress rides the arc and the state word, never the
        // centre.
        for (state in ModelCardState.entries) {
            val card = ModelCardPresentation(
                state = state, completeness = 0.5f, percent = 62,
                sizeLabel = "496 MB",
            )
            assertEquals("496 MB", card.centerLabel())
        }
    }
}
