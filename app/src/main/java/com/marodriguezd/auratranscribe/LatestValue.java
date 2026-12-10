package com.marodriguezd.auratranscribe;

/**
 * Single-slot holder for a value produced faster than it is consumed.
 *
 * <p>{@link #set(String)} keeps only the newest value and {@link #take()} hands it
 * to the consumer once, so a background writer can coalesce a burst of updates
 * without a queue growing in between.</p>
 */
final class LatestValue {
    private String value;

    synchronized void set(String value) {
        this.value = value;
    }

    synchronized String take() {
        String current = value;
        value = null;
        return current;
    }
}
