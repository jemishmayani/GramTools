package com.insula.gramtools.feature.editor

/**
 * The part of the design the Timeline's lanes show: from [startMs], [spanMs] long, out of
 * [lengthMs]: the design's length and a little room after its end ([withRoom]). Not zoomed, it's
 * all of it. Pure math, so it's tested on its own.
 */
data class TimelineWindow(val lengthMs: Long, val startMs: Long = 0L, val spanMs: Long = lengthMs) {
    val endMs: Long get() = startMs + spanMs
    val zoomed: Boolean get() = spanMs < lengthMs
    /** How many times closer than the whole design. */
    val zoom: Float get() = lengthMs.toFloat() / spanMs.coerceAtLeast(1L)

    /** Where design moment [ms] is across a lane [width] wide. */
    fun x(ms: Long, width: Float): Float = (ms - startMs).toFloat() / spanMs.coerceAtLeast(1L) * width

    /** The design moment at [x] across a lane [width] wide. */
    fun ms(x: Float, width: Float): Long = startMs + (x / width * spanMs).toLong()

    /** How long [dx] pixels of a lane [width] wide are. */
    fun duration(dx: Float, width: Float): Long = (dx / width * spanMs).toLong()

    /**
     * Two fingers: [zoom] times closer around [focusX] (where the fingers are), moved by [panX]
     * (fingers moving right show earlier moments). Never closer than [MIN_SPAN_MS] across the lane,
     * never further out than the whole design, never past either end.
     */
    fun pinch(zoom: Float, panX: Float, focusX: Float, width: Float): TimelineWindow {
        if (width <= 0f || lengthMs <= 0L) return this
        val focusMs = startMs + focusX / width * spanMs
        val span = (spanMs / zoom.coerceAtLeast(0.01f)).toLong().coerceIn(minOf(MIN_SPAN_MS, lengthMs), lengthMs)
        val start = focusMs - focusX / width * span - panX / width * span
        return fitted(start.toLong(), span)
    }

    /** Slid along by [byMs] (later moments when it's more than 0), as far as either end. */
    fun slid(byMs: Long): TimelineWindow = fitted(startMs + byMs, spanMs)

    /** Keeps [ms] (the playhead) on screen: when it's off either side, the view jumps so it's near the left. */
    fun showing(ms: Long): TimelineWindow =
        if (!zoomed || ms in startMs..endMs) this else fitted(ms - spanMs / 10, spanMs)

    /** The same view for a design that's now [length] long. */
    fun forLength(length: Long): TimelineWindow =
        if (length == lengthMs) this else TimelineWindow(length).let { if (zoomed) it.fitted(startMs, spanMs.coerceAtMost(length)) else it }

    /** Twice as close around [ms], or the whole design again when already zoomed. */
    fun toggle(ms: Long): TimelineWindow =
        if (zoomed) TimelineWindow(lengthMs) else fitted(ms - lengthMs / 4, (lengthMs / 2).coerceAtLeast(minOf(MIN_SPAN_MS, lengthMs)))

    private fun fitted(start: Long, span: Long): TimelineWindow =
        copy(startMs = start.coerceIn(0L, (lengthMs - span).coerceAtLeast(0L)), spanMs = span)

    companion object {
        /** The closest view: half a second across the lane. */
        const val MIN_SPAN_MS = 500L
        /** What the lanes show of a design [designMs] long: all of it, and room after its end to drag the end marker into. */
        fun withRoom(designMs: Long): Long = designMs + (designMs / 12).coerceAtLeast(500L)

        /**
         * How a timeline [lengthMs] long opens: all of it, or, when its shortest bar ([shortestMs])
         * would be too narrow to read or take hold of, close enough for about [OPEN_BARS] of them.
         */
        fun opening(lengthMs: Long, shortestMs: Long?): TimelineWindow {
            val span = (shortestMs ?: lengthMs).coerceAtLeast(1_000L) * OPEN_BARS
            return if (span * 5 / 4 >= lengthMs) TimelineWindow(lengthMs) else TimelineWindow(lengthMs, 0L, span)
        }

        private const val OPEN_BARS = 4

        private val STEPS = longArrayOf(100, 250, 500, 1000, 2000, 5000, 10_000, 30_000, 60_000)

        /** A tick step (ms) that keeps ticks at least [minGap] pixels apart when [spanMs] fills [width]. */
        fun tickStep(spanMs: Long, width: Float, minGap: Float): Long =
            STEPS.firstOrNull { it.toFloat() / spanMs * width >= minGap } ?: STEPS.last()
    }
}
