package com.marodriguezd.auratranscribe

import java.util.ArrayDeque

internal class SubtitleTranslationQueue {

    class Job(@JvmField val text: String, @JvmField val generation: Int)

    private val jobs = ArrayDeque<Job>()
    private var busy = false
    private var generation = 0

    fun generation(): Int = generation

    fun isEmpty(): Boolean = jobs.isEmpty()

    fun isBusy(): Boolean = busy

    fun canEnqueue(): Boolean = jobs.size < MAX_SIZE

    fun isCurrent(job: Job): Boolean = job.generation == generation

    fun enqueue(text: String): Job? {
        if (!canEnqueue()) return null
        val job = Job(text, generation)
        jobs.addLast(job)
        return job
    }

    fun begin(): Job? {
        if (busy || jobs.isEmpty()) return null
        busy = true
        return jobs.peek()
    }

    fun finish(job: Job): Boolean {
        jobs.remove(job)
        // Only the current job may release the lock: a stale job's
        // callback can land after a reset already handed the lock to the
        // new session's job, and freeing it here would let the pump
        // launch a second, concurrent translation of that job.
        if (!isCurrent(job)) return false
        busy = false
        return true
    }

    fun reset() {
        generation++
        jobs.clear()
        busy = false
    }

    companion object {
        const val MAX_SIZE = 8
    }
}
