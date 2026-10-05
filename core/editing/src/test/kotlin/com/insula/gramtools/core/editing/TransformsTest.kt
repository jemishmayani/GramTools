package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.moved
import com.insula.gramtools.core.editing.geometry.normalizeDegrees
import com.insula.gramtools.core.editing.geometry.parentToArtboard
import com.insula.gramtools.core.editing.geometry.resized
import com.insula.gramtools.core.editing.geometry.rotated
import com.insula.gramtools.core.editing.geometry.snapAngle
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals

class TransformsTest {
    private val none = Affine.Identity

    @Test
    fun moveConvertsIntoParentSpace() {
        assertClose(Vec2(120f, 90f), moved(rect("a", 100f, 100f, 10f, 10f), none, Vec2(20f, -10f)).transform.position.value)
        val p = project(listOf(group("g", 500f, 500f, 200f, 200f, listOf(rect("c", 50f, 50f, 10f, 10f)), scale = Vec2(2f, 2f))))
        val child = p.layers.single().let { (it as GroupNode).children.single() }
        // 20 artboard px is 10 px inside a ×2 group.
        assertClose(Vec2(60f, 50f), moved(child, p.parentToArtboard("c"), Vec2(20f, 0f)).transform.position.value)
    }

    @Test
    fun resizeKeepsOppositeSideFixed() {
        val r = resized(rect("a", 100f, 100f, 100f, 100f), none, Handle.RIGHT, Vec2(250f, 999f), keepAspect = false)
        assertEquals(Size(200f, 100f), r.size)
        assertClose(Vec2(150f, 100f), r.transform.position.value) // left edge still at 50
    }

    @Test
    fun cornerResizeKeepsAspect() {
        // 100×50 box spanning 50..150 × 75..125; drag the top-left corner, bottom-right stays.
        val r = resized(rect("a", 100f, 100f, 100f, 50f), none, Handle.TOP_LEFT, Vec2(0f, 100f), keepAspect = true)
        assertClose(150f, r.size.width)
        assertClose(75f, r.size.height)
        assertClose(Vec2(75f, 87.5f), r.transform.position.value)
    }

    @Test
    fun resizeWorksAlongRotatedAxes() {
        // Rotated 90°: the shape's local right edge points down on the artboard.
        val r = resized(rect("a", 0f, 0f, 100f, 50f, rotation = 90f), none, Handle.RIGHT, Vec2(0f, 150f), keepAspect = false)
        assertClose(200f, r.size.width)
        assertClose(50f, r.size.height)
        assertClose(Vec2(0f, 50f), r.transform.position.value)
    }

    @Test
    fun groupResizeChangesScaleNotSize() {
        val g = group("g", 100f, 100f, 100f, 100f, emptyList())
        val r = resized(g, none, Handle.RIGHT, Vec2(250f, 100f), keepAspect = false)
        assertEquals(Size(100f, 100f), r.size)
        assertClose(Vec2(2f, 1f), r.transform.scale.value)
    }

    @Test
    fun resizeNeverFlipsBelowMinimum() {
        val r = resized(rect("a", 100f, 100f, 100f, 100f), none, Handle.RIGHT, Vec2(-500f, 100f), keepAspect = false, minSize = 1f)
        assertClose(1f, r.size.width)
    }

    @Test
    fun rotateFollowsPointerAndSnaps() {
        val a = rect("a", 0f, 0f, 10f, 10f)
        assertClose(90f, rotated(a, none, Vec2(10f, 0f), Vec2(0f, 10f), snap = false).transform.rotation.value)
        assertEquals(45f, snapAngle(43f))
        assertEquals(40f, snapAngle(40f))
        assertEquals(-90f, normalizeDegrees(270f))
        assertEquals(180f, normalizeDegrees(-180f))
    }

    @Test
    fun lockedProportionsApplyToEdgeHandles() {
        // 100×50 box at (100,100); dragging the right edge to 250 makes it 200 wide, so 100 tall.
        val r = resized(rect("a", 100f, 100f, 100f, 50f), none, Handle.RIGHT, Vec2(250f, 100f), keepAspect = true)
        assertClose(200f, r.size.width)
        assertClose(100f, r.size.height)
        assertClose(Vec2(150f, 100f), r.transform.position.value) // left edge fixed, vertically centered
    }
}
