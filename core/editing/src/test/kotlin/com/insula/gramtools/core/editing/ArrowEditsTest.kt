package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ArrowGeometry
import com.insula.gramtools.core.model.ArrowStyle
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArrowEditsTest {
    private val arrow = ShapeNode(
        id = "a", size = Size(300f, 90f), shape = ShapeType.ARROW,
        transform = Transform(position = Animatable(Vec2(400f, 400f)), rotation = Animatable(30f)),
        fill = Fill.Solid(Color.fromHex("#FF000000")), arrow = ArrowStyle(thickness = 8f),
    )

    @Test
    fun drawnStrokeBecomesATidyUprightPath() {
        // A wobbly L: right along y = 100, then down along x = 300.
        val stroke = (0..50).map { Vec2(100f + it * 4f, 100f + (it % 2) * 0.5f) } + (1..50).map { Vec2(300f + (it % 2) * 0.5f, 100f + it * 4f) }
        val n = ArrowEdits.fromStroke(arrow, stroke, tolerance = 3f)!!
        val a = n.arrow!!
        assertTrue(a.usesPath)
        assertEquals(3, a.points.size) // start, corner, end
        assertEquals(0f, n.transform.rotation.value)
        assertClose(200f, n.size.width, 1f)
        assertClose(200f, n.size.height, 1f)
        assertClose(200f, n.transform.position.value.x, 1f) // box center (pivot)
        assertClose(200f, n.transform.position.value.y, 1f)
        assertClose(0f, a.points.first().x, 0.01f)
        assertClose(1f, a.points.last().y, 0.01f)
    }

    @Test
    fun aTapIsNotAPath() {
        assertNull(ArrowEdits.fromStroke(arrow, listOf(Vec2(10f, 10f), Vec2(11f, 10f)), tolerance = 3f))
    }

    @Test
    fun movingAPointOutsideRefitsTheBoxWithoutMovingTheDrawing() {
        val custom = arrow.copy(arrow = ArrowEdits.customPath(arrow.arrow!!))
        assertEquals(listOf(Vec2(0f, 0.5f), Vec2(1f, 0.5f)), custom.arrow!!.points)
        // Drag the end point 60 px below the box (local pixels).
        val moved = ArrowEdits.refit(ArrowEdits.movePoint(custom, 1, Vec2(300f, 150f)))
        assertClose(300f, moved.size.width, 0.01f)
        assertClose(105f, moved.size.height, 0.01f) // from y 45 to 150
        // The start point stays at the same place on the canvas.
        fun canvas(n: ShapeNode, p: Vec2) = com.insula.gramtools.core.editing.geometry.Affine.rotateDegrees(30.0)
            .mapVector(Vec2(p.x * n.size.width - n.size.width / 2f, p.y * n.size.height - n.size.height / 2f))
            .let { Vec2(it.x + n.transform.position.value.x, it.y + n.transform.position.value.y) }
        val before = canvas(custom, custom.arrow!!.points[0])
        val after = canvas(moved, moved.arrow!!.points[0])
        assertClose(before.x, after.x, 0.01f)
        assertClose(before.y, after.y, 0.01f)
    }

    @Test
    fun moreAndFewerPoints() {
        val s = ArrowStyle(custom = true, points = listOf(Vec2(0f, 0f), Vec2(0.5f, 1f), Vec2(1f, 0f)))
        val more = ArrowEdits.morePoints(s)
        assertEquals(5, more.points.size)
        val fewer = ArrowEdits.fewerPoints(more, 100f, 100f)
        assertEquals(3, fewer.points.size) // the midpoints add nothing to the shape
        assertEquals(2, ArrowEdits.fewerPoints(fewer, 100f, 100f).points.size)
    }

    @Test
    fun smoothnessZeroIsStraightPieces() {
        val pts = listOf(Vec2(0f, 0f), Vec2(10f, 10f), Vec2(20f, 0f))
        val sharp = ArrowGeometry.smoothPath(pts, 0f)
        assertTrue(sharp.all { it.c1 == it.from && it.c2 == it.to })
        val smooth = ArrowGeometry.smoothPath(pts, 1f)
        assertTrue(smooth[0].c2 != smooth[0].to) // rounded into the middle point
        assertEquals(pts.last(), smooth.last().to)
    }
}
