package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class ScratchDeletionTest {

    @Test
    public void removesAnInsertedSuffix() {
        ScratchDeletion.Result r = ScratchDeletion.withoutLastInsertion(
                "Texto previo. La frase dictada", "La frase dictada");
        assertNotNull(r);
        assertEquals("Texto previo. ", r.text);
        assertEquals(14, r.caret);
    }

    @Test
    public void removesTheWholeFieldWhenItIsOnlyTheInsertion() {
        ScratchDeletion.Result r = ScratchDeletion.withoutLastInsertion(
                "La frase dictada", "La frase dictada");
        assertNotNull(r);
        assertEquals("", r.text);
        assertEquals(0, r.caret);
    }

    @Test
    public void removesAnInsertionFollowedOnlyByWhitespace() {
        ScratchDeletion.Result r = ScratchDeletion.withoutLastInsertion(
                "La frase dictada  ", "La frase dictada");
        assertNotNull(r);
        assertEquals("", r.text);
        assertEquals(0, r.caret);
    }

    @Test
    public void removesTheLastOccurrenceNotAnEarlierOne() {
        ScratchDeletion.Result r = ScratchDeletion.withoutLastInsertion(
                "hola y luego hola", "hola");
        assertNotNull(r);
        assertEquals("hola y luego ", r.text);
        assertEquals(13, r.caret);
    }

    @Test
    public void refusesWhenRealTextFollowsTheInsertion() {
        assertNull(ScratchDeletion.withoutLastInsertion(
                "La frase dictada y algo más", "La frase dictada"));
    }

    @Test
    public void refusesWhenTheFieldNoLongerHoldsTheInsertion() {
        assertNull(ScratchDeletion.withoutLastInsertion(
                "Otra cosa distinta", "La frase dictada"));
        assertNull(ScratchDeletion.withoutLastInsertion(
                "La frase", "La frase dictada"));
    }

    @Test
    public void refusesEmptyOrNullInputs() {
        assertNull(ScratchDeletion.withoutLastInsertion(null, "x"));
        assertNull(ScratchDeletion.withoutLastInsertion("x", null));
        assertNull(ScratchDeletion.withoutLastInsertion("x", ""));
        assertNull(ScratchDeletion.withoutLastInsertion("", "x"));
    }
}
