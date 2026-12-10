package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SubtitleDisplayStabilizerTest {

    private static String merge(String locked, String candidate) {
        return SubtitleDisplayStabilizer.mergeLockedPrefixWithCandidate(locked, candidate);
    }

    private static SubtitleDisplayStabilizer withLockedPrefix(String... hypotheses) {
        SubtitleDisplayStabilizer stabilizer = new SubtitleDisplayStabilizer();
        for (String hypothesis : hypotheses) stabilizer.stabilize(hypothesis);
        return stabilizer;
    }

    @Test
    public void partialAlphaScalesAlphaAndKeepsRgb() {
        int base = 0xCC123456;
        int out = SubtitleDisplayStabilizer.withPartialAlpha(base);
        assertEquals(base & 0x00FFFFFF, out & 0x00FFFFFF);
        assertEquals((0xCC * 191) / 255, (out >>> 24) & 0xFF);
        assertEquals(0x00ABCDEF, SubtitleDisplayStabilizer.withPartialAlpha(0x00ABCDEF));
    }

    @Test
    public void prefixHelpersMeasureCharactersAndWholeWords() {
        assertEquals(5, SubtitleDisplayStabilizer.commonPrefixLength("hello world", "hello there"));
        assertEquals(0, SubtitleDisplayStabilizer.commonPrefixLength("abc", "xyz"));
        assertEquals(3, SubtitleDisplayStabilizer.commonPrefixLength("abc", "abc"));
        assertEquals("hello ", SubtitleDisplayStabilizer.longestCommonPrefix("hello world", "hello there"));
        assertEquals("hola mundo",
                SubtitleDisplayStabilizer.longestCommonWordPrefix("hola mundo foo", "hola mundo bar"));
        assertEquals("",
                SubtitleDisplayStabilizer.longestCommonWordPrefix("foo bar", "baz qux"));
    }

    @Test
    public void cjkDominanceIsDetected() {
        assertTrue(SubtitleDisplayStabilizer.isCjkDominant("今天我们学习中文"));
        assertFalse(SubtitleDisplayStabilizer.isCjkDominant("hello world"));
    }

    @Test
    public void theFirstHypothesisIsRenderedAsIs() {
        assertEquals("hello", new SubtitleDisplayStabilizer().stabilize("hello"));
    }

    @Test
    public void thePrefixIsAnchoredAfterRepeatedAgreement() {
        SubtitleDisplayStabilizer stabilizer = withLockedPrefix(
                "hola mundo foo", "hola mundo bar", "hola mundo baz");
        assertEquals("hola mundo", stabilizer.getLockedPrefix());
        assertTrue(stabilizer.stabilize("hola munda qux").startsWith("hola mundo"));
    }

    @Test
    public void resettingTheUtteranceClearsTheLock() {
        SubtitleDisplayStabilizer stabilizer = withLockedPrefix(
                "hola mundo foo", "hola mundo bar", "hola mundo baz");
        stabilizer.resetUtterance();
        assertEquals("", stabilizer.getLockedPrefix());
        assertEquals("xyz", stabilizer.stabilize("xyz"));
        stabilizer.reset();
        assertEquals("", stabilizer.getLockedPrefix());
    }

    @Test
    public void theScrollWindowOnlyMovesForward() {
        SubtitleDisplayStabilizer stabilizer = new SubtitleDisplayStabilizer();
        stabilizer.advanceFirstVisibleSegmentIndex(5);
        stabilizer.advanceFirstVisibleSegmentIndex(3);
        assertEquals(5, stabilizer.getFirstVisibleSegmentIndex());
        stabilizer.advanceFirstVisibleSegmentIndex(7);
        assertEquals(7, stabilizer.getFirstVisibleSegmentIndex());

        stabilizer.advanceFirstVisibleCharOffset(10);
        stabilizer.advanceFirstVisibleCharOffset(4);
        assertEquals(10, stabilizer.getFirstVisibleCharOffset());

        stabilizer.advanceFirstVisibleSegment(9L);
        stabilizer.advanceFirstVisibleSegment(2L);
        assertEquals(9L, stabilizer.getFirstVisibleSegmentId());
    }

    @Test
    public void scrolledOffSegmentsAreRememberedUntilTheWindowResets() {
        SubtitleDisplayStabilizer stabilizer = new SubtitleDisplayStabilizer();
        stabilizer.markScrolledOff(3L);
        assertTrue(stabilizer.isScrolledOff(3L));
        assertFalse(stabilizer.isScrolledOff(4L));
        stabilizer.resetWindow();
        assertFalse(stabilizer.isScrolledOff(3L));
        assertEquals(0, stabilizer.getFirstVisibleSegmentIndex());
    }

    @Test
    public void mergeKeepsWholeWordsWhenAnEarlierWordChanged() {
        assertEquals("Estamos viendo la película de hoy",
                merge("Estamos viendo la", "Estamos mirando la película de hoy"));
    }

    @Test
    public void mergeAppendsTheCandidateTailOnAMatchingPrefix() {
        assertEquals("hola mundo cruel", merge("hola mundo", "hola mundo cruel"));
    }

    @Test
    public void mergeKeepsThePrefixWhenTheCandidateHasNoNewWords() {
        assertEquals("hola mundo", merge("hola mundo", "hola mundo"));
        assertEquals("hola mundo", merge("hola mundo", "hola"));
        assertEquals("hola mundo", merge("hola mundo", ""));
    }

    @Test
    public void mergeHandlesCjkOnCodePointBoundaries() {
        assertEquals("今天我们学习中文", merge("今天我们学习", "我们今天学习中文"));
        assertEquals("今天我们学习", merge("今天我们学习", "今天"));
    }

    @Test
    public void mergeWithoutAPrefixReturnsTheCandidate() {
        assertEquals("hola mundo", merge("", "hola mundo"));
        assertEquals("", merge(null, null));
    }

    @Test
    public void mergeIsIdempotentOnARepeatedCandidate() {
        String once = merge("the quick brown fox", "the quick brown fox jumps");
        assertEquals("the quick brown fox jumps", once);
        assertEquals(once, merge("the quick brown fox", once));
    }

    @Test
    public void stabilizingNeverGluesHalfWords() {
        SubtitleDisplayStabilizer stabilizer = withLockedPrefix(
                "we are going to the market",
                "we are going to the market now",
                "we are going to the market today");
        assertEquals("we are going to the market", stabilizer.getLockedPrefix());
        String out = stabilizer.stabilize("we are going to the markt today at noon");
        assertEquals("we are going to the market today at noon", out);
        assertFalse(out.contains("markettoday"));
    }

    @Test
    public void anUnrelatedHypothesisIsNeverSplicedWithTheLock() {
        SubtitleDisplayStabilizer stabilizer = withLockedPrefix(
                "hola mundo foo", "hola mundo bar", "hola mundo baz");
        assertEquals("buenas noches a todos", stabilizer.stabilize("buenas noches a todos"));
    }
}
