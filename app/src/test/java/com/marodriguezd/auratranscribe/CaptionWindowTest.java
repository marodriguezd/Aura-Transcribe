package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CaptionWindowTest {

    @Test
    public void clampKeepsTheOffsetInsideTheText() {
        assertEquals(0, CaptionWindow.clamp(-5, 10));
        assertEquals(10, CaptionWindow.clamp(25, 10));
        assertEquals(4, CaptionWindow.clamp(4, 10));
        assertEquals(0, CaptionWindow.clamp(0, 0));
    }

    @Test
    public void skipSpacesWalksOverLeadingBlanksOnly() {
        assertEquals(2, CaptionWindow.skipSpaces("  hola", 0));
        assertEquals(3, CaptionWindow.skipSpaces("   hola", 2));
        assertEquals(2, CaptionWindow.skipSpaces("  hola", 2));
        assertEquals(6, CaptionWindow.skipSpaces("  hola", 6));
        assertEquals(0, CaptionWindow.skipSpaces("hola", 0));
        assertEquals(1, CaptionWindow.skipSpaces(" ", 0));
    }

    @Test
    public void visibleStartClampsThenSkipsBlanks() {
        assertEquals(2, CaptionWindow.visibleStart("  hola", 0));
        assertEquals(2, CaptionWindow.visibleStart("  hola", -3));
        assertEquals(6, CaptionWindow.visibleStart("  hola", 99));
        assertEquals(0, CaptionWindow.visibleStart("hola", 0));
        assertEquals(0, CaptionWindow.visibleStart("", 7));
    }

    @Test
    public void tailIndexIsMinusOneWhenTheTailScrollsOut() {
        assertEquals(-1, CaptionWindow.tailIndex(3, 5));
        assertEquals(0, CaptionWindow.tailIndex(5, 5));
        assertEquals(4, CaptionWindow.tailIndex(9, 5));
    }

    @Test
    public void advanceNeverPassesTheEndOfTheText() {
        assertEquals(7, CaptionWindow.advance(5, 2, 20));
        assertEquals(20, CaptionWindow.advance(18, 9, 20));
        assertEquals(4, CaptionWindow.advance(4, 0, 20));
    }
}
