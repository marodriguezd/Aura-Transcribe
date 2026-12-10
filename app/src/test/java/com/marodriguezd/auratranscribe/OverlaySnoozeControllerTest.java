package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class OverlaySnoozeControllerTest {

    private static final long NOW = 1_700_000_000_000L;

    private static final class FakeStore implements OverlaySnoozeController.Storage {
        String value;

        @Override
        public String read() { return value; }

        @Override
        public void write(String value) { this.value = value; }
    }

    private final FakeStore store = new FakeStore();
    private final List<Long> delays = new ArrayList<>();
    private boolean cancelled;
    private final LongConsumer schedule = delays::add;
    private final Runnable cancel = () -> cancelled = true;
    private final OverlaySnoozeController controller =
            new OverlaySnoozeController(store, schedule, cancel);

    @Test
    public void snoozePersistsTheDeadlineAndSchedulesAFullWindow() {
        controller.snooze(NOW);
        assertTrue(controller.isSnoozed());
        assertEquals(Long.toString(NOW + OverlayPillPolicy.SNOOZE_MS), store.value);
        assertEquals(1, delays.size());
        assertEquals(OverlayPillPolicy.SNOOZE_MS, (long) delays.get(0));
    }

    @Test
    public void snoozeOverwritesAPreviousDeadline() {
        controller.snooze(NOW);
        controller.snooze(NOW + 60_000L);
        assertEquals(Long.toString(NOW + 60_000L + OverlayPillPolicy.SNOOZE_MS), store.value);
        assertEquals(2, delays.size());
    }

    @Test
    public void leaveClearsTheMarkerAndCancelsTheReturn() {
        controller.snooze(NOW);
        assertTrue(controller.leave());
        assertFalse(controller.isSnoozed());
        assertNull(store.value);
        assertTrue(cancelled);
    }

    @Test
    public void leaveWhenIdleDoesNothing() {
        assertFalse(controller.leave());
        assertFalse(controller.isSnoozed());
        assertNull(store.value);
        assertFalse(cancelled);
    }

    @Test
    public void restoreWithoutAMarkerStaysIdle() {
        assertFalse(controller.restore(NOW));
        assertFalse(controller.isSnoozed());
        assertTrue(delays.isEmpty());
        assertNull(store.value);
    }

    @Test
    public void restoreSchedulesOnlyTheTimeThatIsLeft() {
        store.value = Long.toString(NOW + 120_000L);
        assertTrue(controller.restore(NOW));
        assertTrue(controller.isSnoozed());
        assertEquals(120_000L, (long) delays.get(0));
    }

    @Test
    public void restoreOfAnExpiredMarkerClearsItAndStaysIdle() {
        store.value = Long.toString(NOW - 1L);
        assertFalse(controller.restore(NOW));
        assertFalse(controller.isSnoozed());
        assertNull(store.value);
        assertTrue(delays.isEmpty());
    }

    @Test
    public void restoreOfALegacyMarkerGivesAFullWindow() {
        store.value = "1234";
        assertTrue(controller.restore(NOW));
        assertTrue(controller.isSnoozed());
        assertEquals(OverlayPillPolicy.SNOOZE_MS, (long) delays.get(0));
        assertEquals("1234", store.value);
    }
}
