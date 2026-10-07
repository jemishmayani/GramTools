package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals

class FrameResizeTest {
    // 400×300 frame showing the middle half of an 800×300-ish photo horizontally.
    private val photo = ImageNode(
        id = "i", assetId = "a", size = Size(400f, 300f),
        transform = Transform(position = Animatable(Vec2(500f, 500f))),
        crop = ImageCrop(0.25f, 0f, 0.75f, 1f),
    )

    private fun photoScale(n: ImageNode) = n.size.width / n.crop.width to n.size.height / n.crop.height

    @Test
    fun widerFrameRevealsMorePhotoAtTheSameScale() {
        val wider = photo.copy(size = Size(600f, 300f)) // dragged the right edge out
        val n = CropMath.keepPhotoScale(photo, wider, anchorX = -1, anchorY = 0)
        assertClose(800f, photoScale(n).first) // same scale: not stretched
        assertClose(0.25f, n.crop.left) // the left edge still shows the same part
        assertClose(0.75f, n.crop.width) // 600 of the photo's 800 px width now shows
    }

    @Test
    fun tallerThanThePhotoScalesUpEvenlyToCover() {
        val taller = photo.copy(size = Size(400f, 450f)) // no more photo above or below
        val n = CropMath.keepPhotoScale(photo, taller, anchorX = 0, anchorY = 0)
        val (sx, sy) = photoScale(n)
        assertClose(sx / 800f, sy / 300f, 0.001f) // scaled evenly in both directions
        assertClose(1f, n.crop.height) // the whole height is used
        assertClose(0.5f, (n.crop.left + n.crop.right) / 2f, 0.001f) // stays centered
    }

    @Test
    fun narrowerFrameTrimsWithoutSqueezing() {
        val narrower = photo.copy(size = Size(200f, 300f)) // dragged the left edge in
        val n = CropMath.keepPhotoScale(photo, narrower, anchorX = 1, anchorY = 0)
        assertClose(800f, photoScale(n).first)
        assertClose(0.75f, n.crop.right) // the right edge stays on the same part
    }

    @Test
    fun oneToOneShapeSquaresTheFrameAroundItsCenterWithoutStretching() {
        val n = CropMath.squareFrame(photo)
        assertEquals(Size(300f, 300f), n.size)
        assertClose(800f, photoScale(n).first) // same scale both ways: not stretched
        assertClose(300f, photoScale(n).second)
        assertClose(0.5f, (n.crop.left + n.crop.right) / 2f, 0.001f) // same middle of the photo
        assertEquals(Vec2(500f, 500f), n.transform.position.value) // center pivot: stays put
    }
}
