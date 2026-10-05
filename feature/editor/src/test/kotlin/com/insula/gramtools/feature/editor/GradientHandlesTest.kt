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
    fun linearHandlesSpanTheBoxAndDraggingTheEndSetsTheAngle() {
        val h = GradientHandles.handles(Fill.LinearGradient(stops, 0f), 200f, 100f)
        assertEquals(Vec2(0f, 50f), h[0].local)
        assertEquals(Vec2(200f, 50f), h[1].local)
        val down = GradientHandles.dragged(Fill.LinearGradient(stops, 0f), GradientHandleKind.END, Vec2(100f, 100f), 200f, 100f)
        assertEquals(90f, (down as Fill.LinearGradient).angleDegrees, 0.01f) // straight down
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
