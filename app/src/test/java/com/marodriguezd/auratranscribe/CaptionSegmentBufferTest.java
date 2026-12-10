package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CaptionSegmentBufferTest {

    @Test
    public void addJoinsSegmentsWithOneTrailingSpace() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        assertEquals("", buffer.text());
        buffer.add("hola", true);
        assertEquals("hola ", buffer.text());
        buffer.add("mundo", true);
        assertEquals("hola mundo ", buffer.text());
    }

    @Test
    public void windowStartStartsAtZeroAndIsSettable() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        assertEquals(0, buffer.windowStart());
        buffer.setWindowStart(3);
        assertEquals(3, buffer.windowStart());
        buffer.add("hola", true);
        assertEquals(3, buffer.windowStart());
    }

    @Test
    public void clearEmptiesSegmentsAndResetsWindow() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        buffer.add("hola", true);
        buffer.setWindowStart(4);
        buffer.clear();
        assertEquals("", buffer.text());
        assertEquals(0, buffer.windowStart());
    }

    @Test
    public void trimDropsTheOldestBeyondTheCap() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        for (int i = 0; i < CaptionSegmentBuffer.MAX_SEGMENTS; i++) {
            buffer.add("s" + i, true);
        }
        buffer.add("extra", true);
        String text = buffer.text();
        assertTrue(text.startsWith("s1 "));
        assertTrue(text.endsWith("extra "));
        assertTrue(!text.contains("s0 "));
    }

    @Test
    public void trimShiftsWindowStartByTheDroppedSegment() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        for (int i = 0; i < CaptionSegmentBuffer.MAX_SEGMENTS; i++) {
            buffer.add("ab", true);
        }
        buffer.setWindowStart(30);
        buffer.add("cd", true);
        assertEquals(27, buffer.windowStart());
    }

    @Test
    public void trimNeverLetsWindowStartGoBelowZero() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        for (int i = 0; i < CaptionSegmentBuffer.MAX_SEGMENTS; i++) {
            buffer.add("ab", true);
        }
        buffer.setWindowStart(1);
        buffer.add("cd", true);
        assertEquals(0, buffer.windowStart());
    }

    @Test
    public void trimNeverDropsANonFinalSegment() {
        CaptionSegmentBuffer buffer = new CaptionSegmentBuffer();
        buffer.add("head", false);
        for (int i = 0; i < CaptionSegmentBuffer.MAX_SEGMENTS; i++) {
            buffer.add("s" + i, true);
        }
        String text = buffer.text();
        assertTrue(text.startsWith("head "));
        assertEquals(25, text.split(" ").length);
    }
}
