package com.marodriguezd.auratranscribe;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Pure-logic tests for {@link ReasoningOutput} (feat/app-layer-dedup):
 * the think-block stripper that keeps a reasoning model's scratchpad
 * out of the post-processed dictation. Characterization tests — they
 * pin the behaviour the two callers (local LLM bridge and harness)
 * already rely on, including the orphan-close quirks.
 */
public class ReasoningOutputTest {

    @Test
    public void textWithoutTagsIsUnchanged() {
        assertEquals("Hello world", ReasoningOutput.stripThinkBlocks("Hello world"));
        assertEquals("", ReasoningOutput.stripThinkBlocks(""));
        assertEquals("a < b and c > d",
                ReasoningOutput.stripThinkBlocks("a < b and c > d"));
    }

    @Test
    public void singleBlockIsRemoved() {
        assertEquals("ab",
                ReasoningOutput.stripThinkBlocks("a<think>secret</think>b"));
        assertEquals("",
                ReasoningOutput.stripThinkBlocks("<think>secret</think>"));
    }

    @Test
    public void surroundingWhitespaceIsPreserved() {
        // Callers trim; the stripper itself must not eat real spacing.
        assertEquals("a  b",
                ReasoningOutput.stripThinkBlocks("a <think>x</think> b"));
    }

    @Test
    public void multipleBlocksAreRemoved() {
        assertEquals("abc", ReasoningOutput.stripThinkBlocks(
                "a<think>1</think>b<think>2</think>c"));
    }

    @Test
    public void tagsAreCaseInsensitive() {
        assertEquals("ab",
                ReasoningOutput.stripThinkBlocks("a<THINK>secret</THINK>b"));
        assertEquals("ab",
                ReasoningOutput.stripThinkBlocks("a<Think>secret</tHiNk>b"));
    }

    @Test
    public void leadingOrphanCloseDropsEverythingBeforeIt() {
        // A model that was cut mid-thought emits the tail of a block:
        // everything up to the stray close tag is reasoning, not text.
        assertEquals("kept",
                ReasoningOutput.stripThinkBlocks("junk</think>kept"));
        assertEquals("kept",
                ReasoningOutput.stripThinkBlocks("</think>kept"));
    }

    @Test
    public void unclosedBlockDropsTheTail() {
        assertEquals("kept",
                ReasoningOutput.stripThinkBlocks("kept<think>secret"));
        assertEquals("",
                ReasoningOutput.stripThinkBlocks("<think>secret"));
    }

    @Test
    public void nestedOpenEndsAtTheFirstClose() {
        assertEquals("kept", ReasoningOutput.stripThinkBlocks(
                "<think>a<think>b</think>kept"));
    }

    @Test
    public void orphanCloseAfterABlockIsKeptVerbatim() {
        // Pinned behaviour: the orphan-close shortcut only applies
        // before the first open tag; a later stray close is plain text.
        assertEquals("mid</think>end", ReasoningOutput.stripThinkBlocks(
                "<think>x</think>mid</think>end"));
    }
}
