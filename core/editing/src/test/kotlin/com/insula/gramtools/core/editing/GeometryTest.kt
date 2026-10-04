package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.hitTest
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GeometryTest {

    @Test
    fun affineComposesAndInverts() {
        val m = Affine.translate(10.0, 20.0) * Affine.rotateDegrees(30.0) * Affine.scale(2.0, 3.0)
        val p = Vec2(7f, -4f)
        assertClose(p, m.invert()!!.map(m.map(p)))
        // Scale is applied first, then translation.
        assertClose(Vec2(12f, 22f), (Affine.translate(10.0, 20.0) * Affine.scale(2.0, 2.0)).map(Vec2(1f, 1f)))
        assertNull(Affine.scale(0.0, 1.0).invert())
    }

    @Test
    fun boundsFollowPivotRotationAndGroups() {
        val p = project(listOf(
            rect("a", 100f, 100f, 40f, 20f),
            rect("b", 100f, 100f, 40f, 20f, rotation = 90f),
            group("g", 500f, 500f, 200f, 200f, listOf(rect("c", 50f, 50f, 20f, 20f)), scale = Vec2(2f, 2f)),
        ))
        assertClose(Rect(80f, 90f, 120f, 110f), p.artboardBounds("a"))
        assertClose(Rect(90f, 80f, 110f, 120f), p.artboardBounds("b"))
        // Child centered at group-local (50,50); group scaled ×2 around its center (500,500).
        assertClose(Rect(380f, 380f, 420f, 420f), p.artboardBounds("c"))
        assertClose(Vec2(380f, 380f), p.localToArtboard("c")!!.map(Vec2(0f, 0f)))
    }

    @Test
    fun hitTestFindsFrontMostVisibleUnlocked() {
        val p = project(listOf(
            rect("back", 100f, 100f, 100f, 100f),
            rect("front", 120f, 120f, 100f, 100f),
            rect("hidden", 100f, 100f, 100f, 100f, hidden = true),
            rect("locked", 100f, 100f, 100f, 100f, locked = true),
        ))
        assertEquals("front", p.hitTest(Vec2(130f, 130f))?.last()?.id)
        assertEquals("back", p.hitTest(Vec2(60f, 60f))?.last()?.id)
        assertNull(p.hitTest(Vec2(400f, 400f)))
    }

    @Test
    fun hitTestUsesRealShape() {
        val p = project(listOf(
            rect("bar", 100f, 100f, 200f, 10f, rotation = 90f), // vertical bar x 95..105, y 0..200
            rect("circle", 500f, 500f, 100f, 100f, type = ShapeType.ELLIPSE),
            rect("rounded", 800f, 500f, 100f, 100f, corner = 40f),
        ))
        assertEquals("bar", p.hitTest(Vec2(100f, 20f))?.last()?.id)
        assertNull(p.hitTest(Vec2(150f, 100f)))
        assertEquals("circle", p.hitTest(Vec2(500f, 500f))?.last()?.id)
        assertNull(p.hitTest(Vec2(455f, 455f))) // inside the box, outside the circle
        assertEquals("rounded", p.hitTest(Vec2(800f, 455f))?.last()?.id)
        assertNull(p.hitTest(Vec2(753f, 453f))) // the cut-off corner
    }

    @Test
    fun hitTestReturnsPathIntoGroupsAndHonorsTolerance() {
        val p = project(listOf(
            group("g", 500f, 500f, 200f, 200f, listOf(rect("child", 50f, 50f, 20f, 20f))),
            rect("thin", 100f, 100f, 100f, 2f),
        ))
        assertEquals(listOf("g", "child"), p.hitTest(Vec2(450f, 450f))?.map { it.id })
        assertNull(p.hitTest(Vec2(500f, 500f))) // empty part of the group box
        assertNull(p.hitTest(Vec2(100f, 105f)))
        assertEquals("thin", p.hitTest(Vec2(100f, 105f), tolerance = 6f)?.last()?.id)
    }
}
