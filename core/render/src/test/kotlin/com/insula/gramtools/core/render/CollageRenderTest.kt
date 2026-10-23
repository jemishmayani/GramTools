package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CellArea
import com.insula.gramtools.core.model.CollageLayout
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Collages draw their cells in the layout's frames, the background in the gaps and margin, and slide backgrounds per slide. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CollageRenderTest {
    private val red = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }
    private val images = object : ImageSource {
        override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = red
    }
    private fun at(x: Float, y: Float) = Transform(position = Animatable(Vec2(x, y)))

    private fun near(actual: Int, expected: Int) =
        listOf(16, 8, 0).all { sh -> abs((actual shr sh and 255) - (expected shr sh and 255)) <= 6 }

    @Test
    fun cellsGapsMarginAndBackground() {
        // 200 x 100 collage at the top left: margin 10, gap 20, two cells side by side; a blue background.
        val collage = CollageNode(
            id = "c", size = Size(200f, 100f), transform = at(100f, 50f),
            layout = CollageLayout("two", columns = listOf(0.5f), areas = listOf(CellArea(0, 0, 1, 1), CellArea(1, 0, 2, 1))),
            gap = 20f, margin = 10f, background = Fill.Solid(Color.fromHex("#FF0000FF")),
            cells = listOf(
                ImageNode(id = "a", size = Size(1f, 1f), transform = at(0f, 0f), assetId = "p"),
                ImageNode(id = "b", size = Size(1f, 1f), transform = at(0f, 0f), assetId = "", placeholder = true),
            ),
        )
        val p = Project(
            id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.CAROUSEL, slideSize = PixelSize(200, 200),
            slides = listOf(Slide("s1"), Slide("s2", background = Fill.Solid(Color.fromHex("#FF00FF00")))),
            background = Fill.Solid(Color.White), layers = listOf(collage),
            assets = mapOf("p" to Asset("p", AssetType.IMAGE, "p.jpg", "p", 40, 40)),
        )
        val bmp = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        DocumentRenderer().apply { this.images = this@CollageRenderTest.images }.render(Canvas(bmp), p, p.artboardRect())
        assertTrue(near(bmp.getPixel(5, 50), 0xFF0000FF.toInt()), "margin shows the background")
        assertTrue(near(bmp.getPixel(100, 50), 0xFF0000FF.toInt()), "the gap shows the background")
        assertTrue(near(bmp.getPixel(50, 50), 0xFFFF0000.toInt()), "the first cell shows its photo")
        assertTrue(!near(bmp.getPixel(150, 50), 0xFF0000FF.toInt()) && !near(bmp.getPixel(150, 50), 0xFFFF0000.toInt()), "the empty cell shows a photo spot")
        assertTrue(near(bmp.getPixel(100, 150), 0xFFFFFFFF.toInt()), "slide 1 has the shared background")
        assertTrue(near(bmp.getPixel(300, 150), 0xFF00FF00.toInt()), "slide 2 has its own background")
    }
}
