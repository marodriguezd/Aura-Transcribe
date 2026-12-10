package com.marodriguezd.auratranscribe;

import java.util.function.LongConsumer;

/** Snooze state of the floating pill: persisted deadline plus its return timer. */
final class OverlaySnoozeController {
    interface Storage {
        String read();

        void write(String value);
    }

    private final Storage storage;
    private final LongConsumer schedule;
    private final Runnable cancel;
    private boolean snoozed;

    OverlaySnoozeController(Storage storage, LongConsumer schedule, Runnable cancel) {
        this.storage = storage;
        this.schedule = schedule;
        this.cancel = cancel;
    }

    boolean isSnoozed() { return snoozed; }

    void snooze(long nowMs) {
        snoozed = true;
        storage.write(OverlayPillPolicy.snoozeMarker(nowMs));
        schedule.accept(OverlayPillPolicy.SNOOZE_MS);
    }

    boolean restore(long nowMs) {
        long remaining = OverlayPillPolicy.snoozeRemaining(storage.read(), nowMs);
        snoozed = remaining > 0L;
        if (remaining < 0L) return false;
        if (remaining == 0L) {
            storage.write(null);
            return false;
        }
        schedule.accept(remaining);
        return true;
    }

    boolean leave() {
        if (!snoozed) return false;
        clear();
        return true;
    }

    /** Ends the snooze without touching the window, for a destroyed service. */
    void clear() {
        snoozed = false;
        cancel.run();
        storage.write(null);
    }
}
