package com.insula.gramtools.core.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Something the app is busy with: a short [label] and, when the amount is known, how far along it
 * is ([done] of [total]). A [total] of 0 means the amount isn't known (the bar sweeps).
 */
data class Work(val label: String, val done: Int = 0, val total: Int = 0) {
    val known: Boolean get() = total > 0
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

    /** "Adding photos · 3 of 8" (the one being worked on), or just the label. */
    val text: String get() = if (known) "$label · ${(done + 1).coerceAtMost(total)} of $total" else label
}

/**
 * Keeps track of the work going on, for one screen. Several jobs can run at once; the newest one
 * still running is [current]. Counts only move forward and never pass the total, and a job always
 * ends (even when it fails or is cancelled), so a bar is never left stuck on screen.
 */
class WorkTracker {
    private val lock = Any()
    private val active = LinkedHashMap<Long, Work>()
    private var nextId = 0L
    private val _current = MutableStateFlow<Work?>(null)
    val current: StateFlow<Work?> = _current.asStateFlow()

    /** One job's handle: report steps as they finish. */
    inner class Job internal constructor(private val id: Long) {
        /** [n] more of the total are finished. */
        fun step(n: Int = 1) = change { it.copy(done = clamp(it.done + n.coerceAtLeast(0), it.total)) }

        /** [done] of [total] are finished (a new total is allowed, but counts never go backwards). */
        fun progress(done: Int, total: Int) = change { w ->
            val t = total.coerceAtLeast(0)
            w.copy(total = t, done = clamp(maxOf(w.done, done), t))
        }

        /** Shows a different [label] for the rest of the job. */
        fun relabel(label: String) = change { it.copy(label = label) }

        private fun change(f: (Work) -> Work) = synchronized(lock) {
            val w = active[id] ?: return@synchronized
            active[id] = f(w)
            publish()
        }
    }

    /** Runs [block] as a job called [label] ([total] steps, or 0 when not known). */
    suspend fun <T> run(label: String, total: Int = 0, block: suspend Job.() -> T): T {
        val id = start(label, total)
        try {
            return Job(id).block()
        } finally {
            finish(id)
        }
    }

    private fun start(label: String, total: Int): Long = synchronized(lock) {
        val id = nextId++
        active[id] = Work(label, 0, total.coerceAtLeast(0))
        publish()
        id
    }

    private fun finish(id: Long) = synchronized(lock) {
        active.remove(id)
        publish()
    }

    private fun publish() {
        _current.value = active.values.lastOrNull()
    }

    private companion object {
        fun clamp(done: Int, total: Int) = if (total > 0) done.coerceIn(0, total) else done.coerceAtLeast(0)
    }
}
