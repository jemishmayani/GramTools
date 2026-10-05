package com.insula.gramtools.feature.editor

/**
 * Counts and times editor work while a finger is dragging, zooming or panning the canvas, so
 * Settings → Performance can show exactly which part is slow. Main thread only; near-zero cost
 * when no gesture is in progress.
 */
object PerfProbe {
    /** True during a canvas gesture (set by the view model). */
    @Volatile var active = false

    private val counts = HashMap<String, Long>()
    private val nanos = HashMap<String, Long>()

    fun count(name: String) {
        if (active) counts[name] = (counts[name] ?: 0L) + 1
    }

    inline fun <T> time(name: String, block: () -> T): T {
        if (!active) return block()
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            addTime(name, System.nanoTime() - start)
        }
    }

    fun addTime(name: String, ns: Long) {
        counts[name] = (counts[name] ?: 0L) + 1
        nanos[name] = (nanos[name] ?: 0L) + ns
    }

    /** Returns and clears everything recorded so far: (counts, nanoseconds). */
    fun drain(): Pair<Map<String, Long>, Map<String, Long>> {
        val result = HashMap(counts) to HashMap(nanos)
        counts.clear()
        nanos.clear()
        return result
    }
}
