package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.containsLocal
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.hitTest
import com.insula.gramtools.core.editing.geometry.resized
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ImageGeometryTest {
    private fun image(mask: MaskShape, w: Float = 100f, h: Float = 100f, corner: Float = 0f) = ImageNode(
        id = "img", size = Size(w, h), assetId = "a", mask = mask, cornerRadius = corner,
        transform = Transform(position = Animatable(Vec2(w / 2f, h / 2f))),
    )

    @Test
    fun masksDecideWhatIsHittable() {
        val corner = Vec2(3f, 3f)
        assertTrue(image(MaskShape.RECT).containsLocal(corner))
        assertFalse(image(MaskShape.RECT, corner = 30f).containsLocal(corner))
        assertFalse(image(MaskShape.ELLIPSE).containsLocal(corner))
        // Arch: round top, square bottom.
        val arch = image(MaskShape.ARCH, h = 150f)
        assertFalse(arch.containsLocal(corner))
        assertTrue(arch.containsLocal(Vec2(3f, 147f)))
        assertTrue(arch.containsLocal(Vec2(50f, 2f)))
        // Hexagon: left/right points, cut corners.
        val hex = image(MaskShape.HEXAGON)
        assertTrue(hex.containsLocal(Vec2(50f, 50f)))
        assertTrue(hex.containsLocal(Vec2(2f, 50f)))
        assertFalse(hex.containsLocal(corner))
    }

    @Test
    fun imagesAreHitTestedAndResizedLikeShapes() {
        val p = project(listOf(image(MaskShape.ELLIPSE)))
        assertEquals("img", p.hitTest(Vec2(50f, 50f))?.single()?.id)
        assertEquals(null, p.hitTest(Vec2(3f, 3f)))
        val r = resized(p.findNode("img")!!, com.insula.gramtools.core.editing.geometry.Affine.Identity, Handle.RIGHT, Vec2(200f, 50f), keepAspect = false)
        assertEquals(Size(200f, 100f), r.size)
        val copy = Edits.duplicate(listOf("img"), listOf("img2")).apply(p).findNode("img2")
        assertTrue(copy is ImageNode)
        assertNotEquals("img", copy.id)
    }
}
