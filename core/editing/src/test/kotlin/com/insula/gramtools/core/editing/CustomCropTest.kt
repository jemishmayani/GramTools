package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals

class CustomCropTest {
    // A 400×300 frame showing the middle half of the photo horizontally: the whole photo is 800 wide.
    private val photo = ImageNode(
        id = "i", assetId = "a", size = Size(400f, 300f),
        transform = Transform(position = Animatable(Vec2(500f, 500f))), // box 300..700 × 350..650
        crop = ImageCrop(0.25f, 0f, 0.75f, 1f),
    )

    @Test
    fun draggingRightEdgeOutRevealsMorePhotoAndKeepsLeftEdge() {
        val n = CropMath.cropEdge(photo, 1, 0, 100f, 0f)
        assertClose(500f, n.size.width)
        assertClose(0.875f, n.crop.right)
        assertClose(Rect(300f, 350f, 800f, 650f), project(listOf(n)).artboardBounds("i"))
    }

    @Test
    fun draggingLeftEdgeInTrimsAndKeepsRightEdge() {
        val n = CropMath.cropEdge(photo, -1, 0, 80f, 0f)
        assertClose(0.35f, n.crop.left)
        assertClose(Rect(380f, 350f, 700f, 650f), project(listOf(n)).artboardBounds("i"))
    }

    @Test
    fun edgesStopAtThePhotoAndNeverCollapse() {
        assertEquals(1f, CropMath.cropEdge(photo, 1, 0, 5000f, 0f).crop.right)
        val squeezed = CropMath.cropEdge(photo, -1, 0, 5000f, 0f)
        assertClose(0.75f - CropMath.MIN_CROP, squeezed.crop.left)
        assertEquals(0f, CropMath.cropEdge(photo, 0, -1, 0f, -500f).crop.top) // already at the top
    }

    @Test
    fun photoStaysPutOnCanvasWhileCropping() {
        // The photo's left edge on the canvas (x = 300 − 0.25 × 800 = 100) must not move.
        val n = CropMath.cropEdge(photo, -1, 0, -150f, 0f)
        val photoLeft = project(listOf(n)).artboardBounds("i")!!.left - n.crop.left * (n.size.width / n.crop.width)
        assertClose(100f, photoLeft)
    }

    @Test
    fun exactTrimPercentages() {
        val n = CropMath.trimPercent(photo, left = 10f, top = 20f, right = 0f, bottom = 0f)
        assertEquals(ImageCrop(0.1f, 0.2f, 1f, 1f), n.crop)
        assertClose(720f, n.size.width) // 0.9 × 800
        assertClose(240f, n.size.height) // 0.8 × 300
    }

    @Test
    fun flippedPhotoCropsTheSideYouSee() {
        // Flipped: the frame's right edge shows the photo's LEFT part.
        val flipped = photo.copy(flipX = true)
        val n = CropMath.cropEdge(flipped, 1, 0, 100f, 0f) // drag the right edge outward
        assertClose(0.125f, n.crop.left) // reveals more of the photo's left side
        assertClose(0.75f, n.crop.right)
        assertClose(Rect(300f, 350f, 800f, 650f), project(listOf(n)).artboardBounds("i"))
    }
}
