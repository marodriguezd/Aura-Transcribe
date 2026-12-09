package dev.notune.transcribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModelDownloadProgressTest {

    @Test
    public void percentIsUnknownWithoutATotal() {
        assertEquals(-1, ModelDownloadProgress.percent(0, 0));
        assertEquals(-1, ModelDownloadProgress.percent(1024, -1));
    }

    @Test
    public void percentRoundsDownAndClampsAtFull() {
        assertEquals(0, ModelDownloadProgress.percent(0, 200));
        assertEquals(49, ModelDownloadProgress.percent(99, 200));
        assertEquals(50, ModelDownloadProgress.percent(100, 200));
        assertEquals(100, ModelDownloadProgress.percent(300, 200));
    }

    @Test
    public void everyChangedEvenPercentIsNotified() {
        assertTrue(ModelDownloadProgress.shouldNotify(0, -1));
        assertTrue(ModelDownloadProgress.shouldNotify(4, 2));
        assertTrue(ModelDownloadProgress.shouldNotify(100, 98));
    }

    @Test
    public void anOddPercentWaitsForTheNextEvenOne() {
        assertFalse(ModelDownloadProgress.shouldNotify(3, 2));
        assertFalse(ModelDownloadProgress.shouldNotify(99, 98));
    }

    @Test
    public void anUnchangedPercentIsNeverNotified() {
        assertFalse(ModelDownloadProgress.shouldNotify(50, 50));
        assertFalse(ModelDownloadProgress.shouldNotify(-1, -1));
    }

    @Test
    public void anUnknownPercentIsNotifiedOnceItChanges() {
        assertTrue(ModelDownloadProgress.shouldNotify(-1, 42));
    }

    @Test
    public void theReservationIsSevenHundredMebibytes() {
        assertEquals(734003200L, ModelDownloadProgress.REQUIRED_BYTES);
    }

    @Test
    public void theSpaceCheckAcceptsExactlyTheReservation() {
        assertTrue(ModelDownloadProgress.hasEnoughSpace(ModelDownloadProgress.REQUIRED_BYTES));
        assertFalse(ModelDownloadProgress.hasEnoughSpace(ModelDownloadProgress.REQUIRED_BYTES - 1L));
    }
}
