package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageEditsTest {
    private fun crop(a: ImageCrop, l: Float, t: Float, r: Float, b: Float) {
        assertClose(l, a.left, what = "left"); assertClose(t, a.top, what = "top")
        assertClose(r, a.right, what = "right"); assertClose(b, a.bottom, what = "bottom")
    }

    @Test
    fun coverKeepsFrameProportions() {
        crop(CropMath.cover(4000, 2000, 100f, 100f), 0.25f, 0f, 0.75f, 1f) // wide photo, square frame
        crop(CropMath.cover(1000, 2000, 100f, 100f), 0f, 0.25f, 1f, 0.75f) // tall photo
        crop(CropMath.cover(1000, 1000, 100f, 100f), 0f, 0f, 1f, 1f)
    }

    @Test
    fun panMovesOppositeAndStaysInsidePhoto() {
        val c = ImageCrop(0.25f, 0f, 0.75f, 1f)
        crop(CropMath.pan(c, 100f, 100f, dx = 20f, dy = 0f), 0.15f, 0f, 0.65f, 1f) // photo moves right
        crop(CropMath.pan(c, 100f, 100f, dx = 500f, dy = 0f), 0f, 0f, 0.5f, 1f) // clamped
    }

    @Test
    fun zoomScalesAroundFocusAndCannotExceedPhoto() {
        val c = ImageCrop(0f, 0f, 1f, 1f)
        crop(CropMath.zoom(c, 2f), 0.25f, 0.25f, 0.75f, 0.75f)
        crop(CropMath.zoom(c, 0.5f), 0f, 0f, 1f, 1f) // can't zoom out past the photo
        crop(CropMath.zoom(c, 2f, focusX = 0f, focusY = 0f), 0f, 0f, 0.5f, 0.5f)
    }

    @Test
    fun reframeChangesAspectAndRecovers() {
        val asset = Asset("a", AssetType.IMAGE, "a.jpg", "a", 1000, 1000)
        val node = image()
        val r = CropMath.reframe(node, asset, aspect = 2f)
        assertEquals(Size(100f, 50f), r.size)
        crop(r.crop, 0f, 0.25f, 1f, 0.75f)
    }

    @Test
    fun replaceKeepsFrameAndEffects() {
        val p = project(listOf(image().copy(border = Border(4f, Color.White))))
        val wide = Asset("w", AssetType.IMAGE, "w.jpg", "w", 2000, 1000)
        val r = ImageEdits.replace("img", wide).apply(p).findNode("img") as ImageNode
        assertEquals("w", r.assetId)
        assertEquals(Size(100f, 100f), r.size)
        assertEquals(Border(4f, Color.White), r.border)
        crop(r.crop, 0.25f, 0f, 0.75f, 1f)
    }

    @Test
    fun effectsAndBackgrounds() {
        val shape = ShapeNode(id = "s", size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2.Zero)), fill = Fill.Solid(Color.Black))
        val p = project(listOf(image(), shape))
        val shadow = Shadow(Color.Black)
        val q = ImageEdits.setShadow(listOf("img", "s"), shadow).apply(ImageEdits.setBorder(listOf("img", "s"), Border(3f, Color.White)).apply(p))
        assertEquals(shadow, (q.findNode("img") as ImageNode).shadow)
        assertEquals(Border(3f, Color.White), (q.findNode("s") as ShapeNode).border)
        val bg = ImageEdits.useAsBackground("img").apply(q).background
        assertTrue(bg is Fill.ImageFill && bg.assetId == "a" && bg.blurRadius == 40f)
        val flipped = ImageEdits.update(listOf("img")) { it.copy(flipX = true) }.apply(p)
        assertTrue((flipped.findNode("img") as ImageNode).flipX)
    }

    private fun image() = ImageNode(
        id = "img", size = Size(100f, 100f), assetId = "a",
        transform = Transform(position = Animatable(Vec2(50f, 50f))),
    )
}
