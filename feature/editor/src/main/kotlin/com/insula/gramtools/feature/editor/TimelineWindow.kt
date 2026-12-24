package com.insula.gramtools.feature.editor

/**
 * The part of the design the Timeline's tracks show: from [startMs], [spanMs] long. The playhead is a
 * line in the middle and the tracks slide under it ([around]), so at the design's start the left half
 * is empty: [startMs] can be less than 0. Pure math, so it's tested on its own.
 */
data class TimelineWindow(val startMs: Long, val spanMs: Long) {
    val endMs: Long get() = startMs + spanMs

    /** The moment in the middle. */
    val middleMs: Long get() = startMs + spanMs / 2

    /** Where design moment [ms] is across a lane [width] wide. */
    fun x(ms: Long, width: Float): Float = (ms - startMs).toFloat() / spanMs.coerceAtLeast(1L) * width

    /** The design moment at [x] across a lane [width] wide. */
    fun ms(x: Float, width: Float): Long = startMs + (x / width * spanMs).toLong()

    /** How long [dx] pixels of a lane [width] wide are. */
    fun duration(dx: Float, width: Float): Long = (dx / width * spanMs).toLong()

    /** Slid along by [byMs] (later moments when it's more than 0), as far as either end of a design [designMs] long is in the middle. */
    fun slid(byMs: Long, designMs: Long): TimelineWindow = around((middleMs + byMs).coerceIn(0L, designMs.coerceAtLeast(0L)), spanMs)

    companion object {
        /** The closest view: half a second across the lane. */
        const val MIN_SPAN_MS = 500L

        /** [spanMs] of the design with [ms] in the middle. */
        fun around(ms: Long, spanMs: Long): TimelineWindow = TimelineWindow(ms - spanMs / 2, spanMs)

        /** The widest view of a design [designMs] long: all of it is in sight wherever the playhead is. */
        fun widest(designMs: Long): Long = (designMs * 21 / 10).coerceAtLeast(MIN_SPAN_MS)

        /** [spanMs] seen [zoom] times closer, in a design [designMs] long. */
        fun zoomed(spanMs: Long, zoom: Float, designMs: Long): Long =
            (spanMs / zoom.coerceAtLeast(0.01f)).toLong().coerceIn(MIN_SPAN_MS, widest(designMs))

        /**
         * How much a timeline of a design [designMs] long shows when it opens: close enough to read
         * its shortest bar ([shortestMs]), about [OPEN_BARS] of them, and never more than the widest view.
         */
        fun opening(designMs: Long, shortestMs: Long?): Long =
            ((shortestMs ?: designMs).coerceAtLeast(1_000L) * OPEN_BARS).coerceAtMost(designMs * 5 / 4).coerceIn(MIN_SPAN_MS, widest(designMs))

        private const val OPEN_BARS = 4

        private val STEPS = longArrayOf(100, 250, 500, 1000, 2000, 5000, 10_000, 30_000, 60_000)

        /** A tick step (ms) that keeps ticks at least [minGap] pixels apart when [spanMs] fills [width]. */
        fun tickStep(spanMs: Long, width: Float, minGap: Float): Long =
            STEPS.firstOrNull { it.toFloat() / spanMs * width >= minGap } ?: STEPS.last()

        /** The next frame after [ms] ([by] = 1) or the one before it (-1), at [FPS] a second, inside the design. */
        fun frameStep(ms: Long, by: Int, designMs: Long): Long {
            val frame = Math.round(ms * FPS / 1000.0)
            return Math.round((frame + by) * 1000.0 / FPS).coerceIn(0L, designMs.coerceAtLeast(0L))
        }

        private const val FPS = 30
    }
}
