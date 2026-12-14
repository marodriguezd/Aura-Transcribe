package com.marodriguezd.auratranscribe;

import java.util.ArrayDeque;

final class SubtitleTranslationQueue {
    static final int MAX_SIZE = 8;

    static final class Job {
        final String text;
        final int generation;
        Job(String text, int generation) {
            this.text = text;
            this.generation = generation;
        }
    }

    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private boolean busy;
    private int generation;

    int generation() { return generation; }
    boolean isEmpty() { return jobs.isEmpty(); }
    boolean isBusy() { return busy; }
    boolean canEnqueue() { return jobs.size() < MAX_SIZE; }
    boolean isCurrent(Job job) { return job.generation == generation; }

    Job enqueue(String text) {
        if (!canEnqueue()) return null;
        Job job = new Job(text, generation);
        jobs.addLast(job);
        return job;
    }

    Job begin() {
        if (busy || jobs.isEmpty()) return null;
        busy = true;
        return jobs.peek();
    }

    boolean finish(Job job) {
        jobs.remove(job);
        // Only the current job may release the lock: a stale job's
        // callback can land after a reset already handed the lock to the
        // new session's job, and freeing it here would let the pump
        // launch a second, concurrent translation of that job.
        if (!isCurrent(job)) return false;
        busy = false;
        return true;
    }

    void reset() {
        generation++;
        jobs.clear();
        busy = false;
    }
}
