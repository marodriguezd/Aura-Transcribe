package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SubtitleTextMetricsTest {

    @Test
    public void cjkCountsIdeographsKanaAndHangulOnly() {
        assertEquals(0, SubtitleTextMetrics.countCjk("hello world"));
        assertEquals(2, SubtitleTextMetrics.countCjk("中文"));
        assertEquals(5, SubtitleTextMetrics.countCjk("こんにちは"));
        assertEquals(2, SubtitleTextMetrics.countCjk("한국"));
        assertEquals(2, SubtitleTextMetrics.countCjk("中a文"));
        assertEquals(0, SubtitleTextMetrics.countCjk(""));
    }

    @Test
    public void punctuationDetectionCoversAsciiAndFullWidth() {
        assertFalse(SubtitleTextMetrics.endsWithPunctuation(null));
        assertFalse(SubtitleTextMetrics.endsWithPunctuation(""));
        assertFalse(SubtitleTextMetrics.endsWithPunctuation("   "));
        assertFalse(SubtitleTextMetrics.endsWithPunctuation("hola"));
        assertTrue(SubtitleTextMetrics.endsWithPunctuation("hola,"));
        assertTrue(SubtitleTextMetrics.endsWithPunctuation("¿qué?"));
        assertTrue(SubtitleTextMetrics.endsWithPunctuation("中文。"));
        assertTrue(SubtitleTextMetrics.endsWithPunctuation("，"));
    }

    @Test
    public void punctuationOnlyIgnoresWhitespaceAndSymbols() {
        assertTrue(SubtitleTextMetrics.isPunctuationOnly(""));
        assertTrue(SubtitleTextMetrics.isPunctuationOnly("   "));
        assertTrue(SubtitleTextMetrics.isPunctuationOnly("...!?"));
        assertTrue(SubtitleTextMetrics.isPunctuationOnly("。、"));
        assertFalse(SubtitleTextMetrics.isPunctuationOnly("a"));
        assertFalse(SubtitleTextMetrics.isPunctuationOnly("1"));
        assertFalse(SubtitleTextMetrics.isPunctuationOnly("... b"));
    }

    @Test
    public void growthIsMeaningfulWhenThereIsNoPreviousText() {
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth("hola", null));
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth("hola", "   "));
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth(null, null));
    }

    @Test
    public void emptyCurrentIsNeverGrowth() {
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth(null, "hola"));
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth("   ", "hola"));
    }

    @Test
    public void closingPunctuationCountsAsGrowth() {
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth("hola mundo.", "hola mundo"));
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth("hola mundo.", "hola mundo."));
    }

    @Test
    public void twoNewCjkCharactersCountAsGrowth() {
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth("中文文", "中"));
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth("中文", "中"));
    }

    @Test
    public void moreWordsCountAsGrowth() {
        assertTrue(SubtitleTextMetrics.hasMeaningfulGrowth("hola mundo cruel", "hola mundo"));
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth("hola", "hola mundo"));
        assertFalse(SubtitleTextMetrics.hasMeaningfulGrowth("hola mundo", "hola mundo"));
    }
}
