package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals

class GradientHandlesTest {
    private val stops = listOf(GradientStop(0f, Color.Black), GradientStop(1f, Color.White))

    @Test
    fun linearHandlesSpanTheBoxUntilAnEndIsDragged() {
        val h = GradientHandles.handles(Fill.LinearGradient(stops, 0f), 200f, 100f)
        assertEquals(Vec2(0f, 50f), h[0].local)
        assertEquals(Vec2(200f, 50f), h[1].local)
    }

    @Test
    fun draggedEndGoesUnderTheFingerEvenOutsideTheObject() {
        val g = GradientHandles.dragged(Fill.LinearGradient(stops, 0f), GradientHandleKind.END, Vec2(300f, 50f), 200f, 100f) as Fill.LinearGradient
        assertEquals(Vec2(0f, 0.5f), g.start) // the other end stays put
        assertEquals(Vec2(1.5f, 0.5f), g.end) // past the right edge
        assertEquals(0f, g.angleDegrees, 0.01f)
        val down = GradientHandles.dragged(g, GradientHandleKind.END, Vec2(0f, 150f), 200f, 100f) as Fill.LinearGradient
        assertEquals(90f, down.angleDegrees, 0.01f) // straight down from the start
    }

    @Test
    fun angleTurnsAroundTheMiddleKeepingLength() {
        val g = Fill.LinearGradient(stops, 0f, start = Vec2(0f, 0.5f), end = Vec2(1f, 0.5f))
        val turned = GradientHandles.rotated(g, 90f)
        assertEquals(0.5f, turned.start!!.x, 0.001f)
        assertEquals(0f, turned.start!!.y, 0.001f)
        assertEquals(1f, turned.end!!.y, 0.001f)
    }

    @Test
    fun theAngleIsTheOneSeenOnATallBoxToo() {
        // Dragged on a 100 × 200 box, then turned with the slider: 45° is halfway between across and down there.
        val g = GradientHandles.dragged(Fill.LinearGradient(stops, 0f), GradientHandleKind.END, Vec2(60f, 100f), 100f, 200f) as Fill.LinearGradient
        val turned = GradientHandles.rotated(g, 45f, 100f, 200f)
        val (a, b) = GradientHandles.linearEnds(turned, 100f, 200f)
        assertEquals(b.x - a.x, b.y - a.y, 0.01f)
        assertEquals(60f, kotlin.math.hypot(b.x - a.x, b.y - a.y), 0.01f)
        // Turned to the angle it has, nothing moves.
        assertEquals(g.end!!.x, GradientHandles.rotated(g, g.angleDegrees, 100f, 200f).end!!.x, 0.001f)
    }

    @Test
    fun radialCenterAndSizeFollowTheHandles() {
        val moved = GradientHandles.dragged(Fill.RadialGradient(stops), GradientHandleKind.CENTER, Vec2(50f, 25f), 200f, 100f) as Fill.RadialGradient
        assertEquals(Vec2(0.25f, 0.25f), moved.center)
        val sized = GradientHandles.dragged(moved, GradientHandleKind.RADIUS, Vec2(150f, 25f), 200f, 100f) as Fill.RadialGradient
        assertEquals(0.5f, sized.radius, 0.001f) // 100 px of a 200 px box
    }

    @Test
    fun solidColorsHaveNoHandles() {
        assertEquals(emptyList(), GradientHandles.handles(Fill.Solid(Color.Black), 100f, 100f))
    }
}
