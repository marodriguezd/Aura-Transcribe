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
        busy = false;
        jobs.remove(job);
        return isCurrent(job);
    }

    void reset() {
        generation++;
        jobs.clear();
        busy = false;
    }
}
