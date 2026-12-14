package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * The final dictionary stage at its Java seam. The native phonetic
 * corrector behind it is pinned by the Rust batteries (phrase pairs,
 * delivered-form matching, no chaining); here a stand-in corrector pins
 * the stage's own contract: what reaches it is corrected, what is
 * already correct is untouched, and degenerate inputs or a degenerate
 * corrector can never eat a dictation.
 */
public class FinalDictionaryStageTest {

    /** One phrase pair and one word pair, standing in for the native
     *  phonetic corrector. */
    private static String fakeCorrect(String text) {
        return text.replace("mi arma", "mi alma").replace("madriz", "Madrid");
    }

    @Before
    public void installFakeCorrector() {
        FinalDictionaryStage.setCorrectorForTest(FinalDictionaryStageTest::fakeCorrect);
    }

    @After
    public void restoreProductionCorrector() {
        FinalDictionaryStage.resetCorrectorForTest();
    }

    @Test
    public void refinementOutputWithAKnownWrongFormIsDeliveredCorrected() {
        // The shape a refinement hands back when it kept the user's pet
        // error: a polished sentence with the wrong words intact. The
        // stage runs after refinement, so the pair still wins.
        assertEquals("En resumen, te lo digo desde mi alma.",
                FinalDictionaryStage.apply("En resumen, te lo digo desde mi arma."));
    }

    @Test
    public void alreadyCorrectTextPassesUnchanged() {
        String s = "Te lo digo desde mi alma: vivo en Madrid desde 1982.";
        assertEquals(s, FinalDictionaryStage.apply(s));
    }

    @Test
    public void digitsAndPunctuationFromEarlierStagesAreNotMangled() {
        // Cleanup already resolved the digits and the punctuation by
        // the time this stage runs; only the pair fires.
        assertEquals("Vivo en Madrid desde 1982, a las 3.5 en punto.",
                FinalDictionaryStage.apply(
                        "Vivo en madriz desde 1982, a las 3.5 en punto."));
    }

    @Test
    public void applyingTheStageTwiceChangesNothingFurther() {
        // The no-refinement path and the refinement path converge on the
        // same single application per dictation; a second application
        // (never expected in the wiring) is still a no-op, so no path
        // can double-correct.
        String once = FinalDictionaryStage.apply("te lo digo desde mi arma");
        assertEquals("te lo digo desde mi alma", once);
        assertEquals(once, FinalDictionaryStage.apply(once));
    }

    @Test
    public void nullAndBlankTextPassThrough() {
        assertNull(FinalDictionaryStage.apply(null));
        assertEquals("", FinalDictionaryStage.apply(""));
        assertEquals("   ", FinalDictionaryStage.apply("   "));
    }

    @Test
    public void aCorrectorReturningNullKeepsTheOriginalText() {
        FinalDictionaryStage.setCorrectorForTest(text -> null);
        assertEquals("sin cambios", FinalDictionaryStage.apply("sin cambios"));
    }

    @Test
    public void productionCorrectorIsIdentityWithoutTheNativeLibrary() {
        FinalDictionaryStage.resetCorrectorForTest();
        String s = "te lo digo desde mi arma";
        assertSame(s, FinalDictionaryStage.apply(s));
    }
}
