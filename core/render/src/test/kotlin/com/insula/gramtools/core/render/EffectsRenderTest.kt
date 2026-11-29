package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class EffectsRenderTest {
    private fun project(vararg layers: Node, assets: Map<String, Asset> = emptyMap(), width: Int = 100, height: Int = 100) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST,
        slideSize = PixelSize(width, height), slides = listOf(Slide("s")), background = Fill.Solid(Color.White),
        layers = layers.toList(), assets = assets,
    )

    private fun render(p: Project, images: ImageSource? = null): Bitmap {
        val bmp = Bitmap.createBitmap(p.artboardWidth, p.artboardHeight, Bitmap.Config.ARGB_8888)
        DocumentRenderer().apply { this.images = images }.render(Canvas(bmp), p, p.artboardRect())
        return bmp
    }

    private fun box(border: Border? = null, shadow: Shadow? = null) = ShapeNode(
        id = "s", size = Size(40f, 40f), transform = Transform(position = Animatable(Vec2(50f, 50f))),
        fill = Fill.Solid(Color.fromHex("#FF00FF00")), border = border, shadow = shadow,
    )

    private fun red(p: Int) = p shr 16 and 0xFF
    private fun green(p: Int) = p shr 8 and 0xFF

    @Test
    fun boxBlurSpreadsAndKeepsFlatAreas() {
        val flat = IntArray(25) { 0xFF808080.toInt() }
        Blur.boxBlur(flat, 5, 5, 2)
        assertTrue(flat.all { it == 0xFF808080.toInt() })
        val dot = IntArray(81).also { it[40] = 0xFFFFFFFF.toInt() }
        Blur.boxBlur(dot, 9, 9, 1)
        assertTrue(dot[40] ushr 24 in 1..254, "center softened")
        assertTrue(dot[41] ushr 24 > 0 && dot[49] ushr 24 > 0, "neighbors received some")
    }

    @Test
    fun borderIsDrawnInsideTheOutline() {
        val bmp = render(project(box(border = Border(6f, Color.fromHex("#FFFF0000")))))
        assertEquals(255, red(bmp.getPixel(32, 50))) // 2 px inside the left edge (30)
        assertEquals(255, green(bmp.getPixel(50, 50))) // middle still green
        assertEquals(0xFFFFFFFF.toInt(), bmp.getPixel(27, 50)) // nothing outside the shape
    }

    @Test
    fun outsideBorderSurroundsTheShape() {
        val bmp = render(project(box(border = Border(6f, Color.fromHex("#FFFF0000"), BorderPosition.OUTSIDE))))
        assertEquals(255, red(bmp.getPixel(27, 50))) // 3 px outside the left edge (30)
        assertEquals(255, green(bmp.getPixel(32, 50))) // shape edge untouched
        assertEquals(0xFFFFFFFF.toInt(), bmp.getPixel(21, 50)) // beyond the 6 px border
    }

    @Test
    fun centerBorderStraddlesTheOutline() {
        val bmp = render(project(box(border = Border(6f, Color.fromHex("#FFFF0000"), BorderPosition.CENTER))))
        assertEquals(255, red(bmp.getPixel(28, 50))) // outside half
        assertEquals(255, red(bmp.getPixel(31, 50))) // inside half
        assertEquals(255, green(bmp.getPixel(36, 50)))
        assertEquals(0xFFFFFFFF.toInt(), bmp.getPixel(24, 50))
    }

    @Test
    fun aFrameOutsideTheShapeCastsTheShadowToo() {
        // Shape 30..70, a 10 px frame outside it (20..80), the shadow 12 px lower: it reaches 92.
        val bmp = render(project(box(border = Border(10f, Color.fromHex("#FFFF0000"), BorderPosition.OUTSIDE), shadow = Shadow(Color.Black, blur = 2f, offset = Vec2(0f, 12f)))))
        val belowFrame = bmp.getPixel(50, 88)
        assertTrue(red(belowFrame) < 200, "expected the frame's shadow below it, was ${"#%08X".format(belowFrame)}")
    }

    @Test
    fun shadowDarkensBelowAndBeside() {
        val bmp = render(project(box(shadow = Shadow(Color.Black, blur = 6f, offset = Vec2(0f, 10f)))))
        val below = bmp.getPixel(50, 75) // under the shape's bottom edge (70)
        assertTrue(red(below) < 200, "expected shadow below, was ${"#%08X".format(below)}")
        assertEquals(0xFFFFFFFF.toInt(), bmp.getPixel(50, 5)) // far above: untouched
    }

    @Test
    fun imageBlurMixesNeighboringColors() {
        val photo = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 100) for (y in 0 until 100) setPixel(x, y, if (x < 50) 0xFFFF0000.toInt() else 0xFF0000FF.toInt())
        }
        val asset = Asset("a", AssetType.IMAGE, "a.png", "a", 100, 100)
        val source = object : ImageSource { override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = photo }
        val img = ImageNode(
            id = "i", size = Size(100f, 100f), assetId = "a", blur = com.insula.gramtools.core.model.BlurEffect(amount = 10f),
            transform = Transform(position = Animatable(Vec2(50f, 50f))),
        )
        val bmp = render(project(img, assets = mapOf("a" to asset)), source)
        val seam = bmp.getPixel(50, 50)
        assertTrue(red(seam) in 40..215 && (seam and 0xFF) in 40..215, "seam should mix red and blue, was ${"#%08X".format(seam)}")
        assertTrue(red(bmp.getPixel(5, 50)) > 200, "far from the seam stays red")
    }

    @Test
    fun zoomBlurDoesNotMagnifyLargePhotos() {
        // A 4000-px-wide photo (bigger than the reduced working copy): left quarter red, rest blue.
        val photo = Bitmap.createBitmap(4000, 400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF0000FF.toInt())
            android.graphics.Canvas(this).drawRect(0f, 0f, 1000f, 400f, android.graphics.Paint().apply { color = 0xFFFF0000.toInt() })
        }
        val asset = Asset("a", AssetType.IMAGE, "a.png", "a", 4000, 400)
        val source = object : ImageSource { override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = photo }
        val img = ImageNode(
            id = "i", size = Size(400f, 40f), assetId = "a",
            blur = com.insula.gramtools.core.model.BlurEffect(
                type = com.insula.gramtools.core.model.BlurType.ZOOM, amount = 20f, center = Vec2(0f, 0.5f),
            ),
            transform = Transform(position = Animatable(Vec2(200f, 20f))),
        )
        val bmp = render(project(img, assets = mapOf("a" to asset), width = 400, height = 40), source)
        // Streaks spread the red edge (at x = 100) a little; magnification would push it past x = 108.
        val p = bmp.getPixel(108, 20)
        assertTrue((p and 0xFF) > red(p), "pixel past the streaks should stay blue, was ${"#%08X".format(p)}")
        assertTrue(red(bmp.getPixel(50, 20)) > 200, "deep in the red part stays red")
    }

    @Test
    fun multiplyBlendDarkensWhatIsBeneath() {
        val red = ShapeNode(
            id = "r", size = Size(60f, 60f), fill = Fill.Solid(Color.fromHex("#FFFF0000")),
            transform = Transform(position = Animatable(Vec2(50f, 50f))),
            blend = com.insula.gramtools.core.model.BlendMode.MULTIPLY,
        )
        val p = project(red).copy(background = Fill.Solid(Color.fromHex("#FF808080")))
        val px = render(p).getPixel(50, 50)
        // Multiply: red × grey = dark red (128, 0, 0), not plain red.
        assertTrue(red(px) in 118..138 && (px shr 8 and 0xFF) < 10, "multiply should give dark red, was ${"#%08X".format(px)}")
    }
}
