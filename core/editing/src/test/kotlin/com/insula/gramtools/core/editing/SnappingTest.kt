package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SnappingTest {

    @Test
    fun targetsCoverArtboardSlidesAndOtherObjects() {
        val p = project(
            listOf(rect("me", 50f, 50f, 10f, 10f), rect("other", 250f, 50f, 20f, 20f), rect("hidden", 70f, 70f, 2f, 2f, hidden = true)),
            slides = 2, slide = PixelSize(200, 100),
        )
        val t = Snapping.targets(p, exclude = setOf("me"))
        val xs = t.xs.associate { it.value to it.kind }
        assertEquals(SnapKind.ARTBOARD, xs[0f])
        assertEquals(SnapKind.ARTBOARD, xs[200f]) // artboard center beats the slide edge at the same spot
        assertEquals(SnapKind.SLIDE, xs[100f])
        assertEquals(SnapKind.SLIDE, xs[300f])
        assertEquals(SnapKind.OBJECT, xs[240f])
        assertTrue(55f !in xs && 69f !in xs) // self and hidden excluded
    }

    @Test
    fun snapsNearestEdgeWithinThreshold() {
        val t = SnapTargets(
            xs = listOf(SnapLine(0f, SnapKind.ARTBOARD), SnapLine(100f, SnapKind.OBJECT)),
            ys = listOf(SnapLine(50f, SnapKind.ARTBOARD)),
        )
        val r = Snapping.snapMove(Rect(3f, 41f, 23f, 61f), t, threshold = 5f) // left 3→0; center 51→50
        assertEquals(-3f, r.dx)
        assertEquals(-1f, r.dy)
        assertEquals(listOf(SnapLine(0f, SnapKind.ARTBOARD)), r.linesX)
        assertEquals(listOf(SnapLine(50f, SnapKind.ARTBOARD)), r.linesY)
    }

    @Test
    fun noSnapBeyondThreshold() {
        val t = SnapTargets(listOf(SnapLine(0f, SnapKind.ARTBOARD)), emptyList())
        assertEquals(SnapResult.None, Snapping.snapMove(Rect(10f, 10f, 20f, 20f), t, threshold = 5f))
    }

    @Test
    fun picksTheClosestCandidate() {
        val t = SnapTargets(listOf(SnapLine(100f, SnapKind.OBJECT), SnapLine(52f, SnapKind.SLIDE)), emptyList())
        // Right edge 98 is 2 from 100; center 49 is 3 from 52: the edge wins.
        assertEquals(2f, Snapping.snapMove(Rect(0f, 0f, 98f, 10f), t, threshold = 5f).dx)
    }

    @Test
    fun thresholdScalesWithZoomAndValuesSnap() {
        assertEquals(16f, Snapping.threshold(8f, zoom = 0.5f))
        assertEquals(4f, Snapping.threshold(8f, zoom = 2f))
        val lines = listOf(SnapLine(540f, SnapKind.ARTBOARD))
        assertEquals(540f, Snapping.snapValue(536f, lines, 5f)!!.first)
        assertNull(Snapping.snapValue(530f, lines, 5f))
    }

    @Test
    fun emptyResultConstant() {
        assertSame(SnapResult.None, SnapResult.None)
    }
}
