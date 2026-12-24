package com.insula.gramtools.feature.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimelineWindowTest {
    @Test
    fun thereIsRoomAfterTheEndToDragItInto() {
        for (len in listOf(1_000L, 15_000L, 180_000L)) {
            val v = TimelineWindow(TimelineWindow.withRoom(len))
            val end = v.x(len, 1000f)
            assertTrue(end in 600f..960f, "the end of $len ms is at $end")
            assertEquals(len.toFloat(), v.ms(end, 1000f).toFloat(), 2f)
        }
    }

    private val whole = TimelineWindow(10_000)

    @Test
    fun pinchingZoomsAroundTheFingers() {
        // Twice as close with the fingers a quarter of the way across: that moment stays under them.
        val z = whole.pinch(zoom = 2f, panX = 0f, focusX = 250f, width = 1000f)
        assertEquals(5000L, z.spanMs)
        assertEquals(2500L, z.ms(250f, 1000f))
        assertTrue(z.zoomed)
        assertEquals(2f, z.zoom)
        // Moving the fingers right shows earlier moments; it stops at the start.
        val panned = z.pinch(1f, panX = 100f, focusX = 250f, width = 1000f)
        assertEquals(z.startMs - 500L, panned.startMs)
        assertEquals(0L, z.pinch(1f, panX = 5000f, focusX = 0f, width = 1000f).startMs)
        assertEquals(5000L, z.pinch(1f, panX = -5000f, focusX = 0f, width = 1000f).startMs)
    }

    @Test
    fun zoomStopsAtHalfASecondAndAtTheWholeDesign() {
        assertEquals(TimelineWindow.MIN_SPAN_MS, whole.pinch(100f, 0f, 500f, 1000f).spanMs)
        assertEquals(10_000L, whole.pinch(0.1f, 0f, 500f, 1000f).spanMs)
        assertFalse(whole.pinch(0.1f, 0f, 500f, 1000f).zoomed)
        // A design shorter than half a second can't zoom.
        assertEquals(300L, TimelineWindow(300).pinch(10f, 0f, 0f, 100f).spanMs)
    }

    @Test
    fun thePlayheadStaysInView() {
        val z = TimelineWindow(10_000, 0, 2000)
        assertEquals(z, z.showing(1500))
        val moved = z.showing(6000)
        assertTrue(6000L in moved.startMs..moved.endMs)
        assertEquals(whole, whole.showing(9000))
        // The toggle zooms in around the playhead and back out.
        val t = whole.toggle(5000)
        assertEquals(5000L, t.spanMs)
        assertTrue(5000L in t.startMs..t.endMs)
        assertEquals(whole, t.toggle(0))
    }

    @Test
    fun aLengthChangeKeepsTheViewInside() {
        val z = TimelineWindow(10_000, 8000, 2000)
        val shorter = z.forLength(6000)
        assertEquals(6000L, shorter.endMs)
        assertEquals(TimelineWindow(4000), whole.forLength(4000))
    }

    @Test
    fun ticksStayApart() {
        assertEquals(1000L, TimelineWindow.tickStep(10_000, 1000f, 60f))
        assertEquals(100L, TimelineWindow.tickStep(500, 1000f, 60f))
        assertEquals(60_000L, TimelineWindow.tickStep(10_000_000, 100f, 60f))
    }

    @Test
    fun aLongReelOfShortPhotosOpensCloseEnoughToReadAndSlidesAlong() {
        // Nine photos of 4 s: about four of them fill the lane.
        val v = TimelineWindow.opening(TimelineWindow.withRoom(36_000), 4_000)
        assertEquals(16_000L, v.spanMs)
        assertEquals(0L, v.startMs)
        val on = v.slid(5_000)
        assertEquals(5_000L, on.startMs)
        assertEquals(16_000L, on.spanMs)
        assertEquals(v.lengthMs, v.slid(900_000).endMs, "it stops at the end")
        assertEquals(0L, v.slid(-3_000).startMs, "and at the start")
        // Nothing to gain: all of it shows.
        assertFalse(TimelineWindow.opening(8_000, 3_000).zoomed)
        assertFalse(TimelineWindow.opening(30_000, null).zoomed)
        // Very short bars don't open it closer than a few seconds.
        assertEquals(4_000L, TimelineWindow.opening(60_000, 100).spanMs)
    }
}
