package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SubtitleTranslationQueueTest {

    @Test
    public void enqueueFillsUpToTheCap() {
        SubtitleTranslationQueue q = new SubtitleTranslationQueue();
        for (int i = 0; i < SubtitleTranslationQueue.MAX_SIZE; i++) {
            assertTrue(q.canEnqueue());
            q.enqueue("t" + i);
        }
        assertFalse(q.canEnqueue());
        assertNull(q.enqueue("overflow"));
    }

    @Test
    public void beginIsSingleFlightAndFifo() {
        SubtitleTranslationQueue q = new SubtitleTranslationQueue();
        assertNull(q.begin());
        SubtitleTranslationQueue.Job a = q.enqueue("a");
        SubtitleTranslationQueue.Job b = q.enqueue("b");
        assertSame(a, q.begin());
        assertTrue(q.isBusy());
        assertNull(q.begin());
        assertTrue(q.finish(a));
        assertFalse(q.isBusy());
        assertSame(b, q.begin());
    }

    @Test
    public void jobsFromABeforeResetAreStale() {
        SubtitleTranslationQueue q = new SubtitleTranslationQueue();
        int before = q.generation();
        SubtitleTranslationQueue.Job job = q.enqueue("a");
        assertTrue(q.isCurrent(job));
        q.reset();
        assertEquals(before + 1, q.generation());
        assertFalse(q.isCurrent(job));
        assertFalse(q.finish(job));
        assertTrue(q.isEmpty());
        assertFalse(q.isBusy());
    }

    @Test
    public void resetClearsBusyState() {
        SubtitleTranslationQueue q = new SubtitleTranslationQueue();
        q.enqueue("a");
        q.begin();
        assertTrue(q.isBusy());
        q.reset();
        assertFalse(q.isBusy());
        assertTrue(q.isEmpty());
        assertNull(q.begin());
    }

    @Test
    public void enqueueAfterResetUsesTheNewGeneration() {
        SubtitleTranslationQueue q = new SubtitleTranslationQueue();
        SubtitleTranslationQueue.Job old = q.enqueue("old");
        q.reset();
        SubtitleTranslationQueue.Job fresh = q.enqueue("fresh");
        assertFalse(q.isCurrent(old));
        assertTrue(q.isCurrent(fresh));
    }
}
