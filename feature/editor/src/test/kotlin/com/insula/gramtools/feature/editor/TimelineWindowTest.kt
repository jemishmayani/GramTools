package com.insula.gramtools.feature.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineWindowTest {
    @Test
    fun thePlayheadIsAlwaysInTheMiddle() {
        for (span in listOf(500L, 4_000L, 16_000L)) for (t in listOf(0L, 1_234L, 36_000L)) {
            val v = TimelineWindow.around(t, span)
            assertEquals(500f, v.x(t, 1000f), 1f)
            assertEquals(t.toFloat(), v.ms(500f, 1000f).toFloat(), 2f)
        }
        // At the start, the left half is before the design.
        assertEquals(-2_000L, TimelineWindow.around(0, 4_000).startMs)
    }

    @Test
    fun slidingStopsWithEitherEndInTheMiddle() {
        val v = TimelineWindow.around(4_000, 16_000)
        assertEquals(9_000L, v.slid(5_000, 36_000).middleMs)
        assertEquals(0L, v.slid(-9_000, 36_000).middleMs)
        assertEquals(36_000L, v.slid(900_000, 36_000).middleMs)
        assertEquals(16_000L, v.slid(5_000, 36_000).spanMs)
    }

    @Test
    fun zoomStopsAtHalfASecondAndAtTheWholeDesign() {
        assertEquals(8_000L, TimelineWindow.zoomed(16_000, 2f, 36_000))
        assertEquals(TimelineWindow.MIN_SPAN_MS, TimelineWindow.zoomed(16_000, 1000f, 36_000))
        val all = TimelineWindow.zoomed(16_000, 0.01f, 36_000)
        assertEquals(TimelineWindow.widest(36_000), all)
        // All of the design is in sight then, wherever the playhead is.
        for (t in listOf(0L, 20_000L, 36_000L)) {
            val v = TimelineWindow.around(t, all)
            assertTrue(v.x(0, 1000f) >= 0f && v.x(36_000, 1000f) <= 1000f, "at $t")
        }
    }

    @Test
    fun itOpensCloseEnoughToRead() {
        // Nine photos of 4 s: about four of them fill the lane.
        assertEquals(16_000L, TimelineWindow.opening(36_000, 4_000))
        // Nothing to come closer for: a little more than the whole design.
        assertEquals(10_000L, TimelineWindow.opening(8_000, 3_000))
        assertEquals(37_500L, TimelineWindow.opening(30_000, null))
        // Very short bars don't open it closer than a few seconds.
        assertEquals(4_000L, TimelineWindow.opening(60_000, 100))
    }

    @Test
    fun aFrameAtATime() {
        assertEquals(33L, TimelineWindow.frameStep(0, 1, 5_000))
        assertEquals(67L, TimelineWindow.frameStep(33, 1, 5_000))
        assertEquals(33L, TimelineWindow.frameStep(67, -1, 5_000))
        assertEquals(0L, TimelineWindow.frameStep(0, -1, 5_000))
        assertEquals(5_000L, TimelineWindow.frameStep(5_000, 1, 5_000))
        // Thirty of them are a second, there and back.
        var t = 1_000L
        repeat(30) { t = TimelineWindow.frameStep(t, 1, 5_000) }
        assertEquals(2_000L, t)
        repeat(30) { t = TimelineWindow.frameStep(t, -1, 5_000) }
        assertEquals(1_000L, t)
    }

    @Test
    fun ticksStayApart() {
        assertEquals(1000L, TimelineWindow.tickStep(10_000, 1000f, 60f))
        assertEquals(100L, TimelineWindow.tickStep(500, 1000f, 60f))
        assertEquals(60_000L, TimelineWindow.tickStep(10_000_000, 100f, 60f))
    }
}
