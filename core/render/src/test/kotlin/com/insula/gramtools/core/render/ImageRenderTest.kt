package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageFit
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ImageRenderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val gray = 0xFF808080.toInt()

    /** 100×100 photo: left half red, right half blue. */
    private val photo: Bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 100) for (y in 0 until 100) setPixel(x, y, if (x < 50) red else blue)
    }
    private val asset = Asset("a", AssetType.IMAGE, "a.png", "a", 100, 100)
    private val source = object : ImageSource {
        override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = photo
    }

    private fun project(image: ImageNode? = null, background: Fill = Fill.Solid(Color.White)) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST,
        slideSize = PixelSize(100, 100), slides = listOf(Slide("s")), background = background,
        layers = listOfNotNull(image), assets = mapOf("a" to asset),
    )

    private fun image(
        crop: ImageCrop = ImageCrop.Full, flipX: Boolean = false, mask: MaskShape = MaskShape.RECT,
        adjust: Adjustments = Adjustments(),
    ) = ImageNode(
        id = "i", size = Size(100f, 100f), assetId = "a", crop = crop, flipX = flipX, mask = mask, adjust = adjust,
        transform = Transform(position = Animatable(Vec2(50f, 50f))),
    )

    private fun render(p: Project, images: ImageSource? = source): Bitmap {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        DocumentRenderer().apply { this.images = images }.render(Canvas(bmp), p, p.artboardRect())
        return bmp
    }

    private fun assertPixel(bmp: Bitmap, x: Int, y: Int, expected: Int, tolerance: Int = 4) {
        val a = bmp.getPixel(x, y)
        val ok = listOf(24, 16, 8, 0).all { s -> abs((a shr s and 0xFF) - (expected shr s and 0xFF)) <= tolerance }
        assertTrue(ok, "Pixel ($x,$y) was ${"#%08X".format(a)}, expected ${"#%08X".format(expected)}")
    }

    @Test
    fun drawsThePhoto() {
        val bmp = render(project(image()))
        assertPixel(bmp, 20, 50, red)
        assertPixel(bmp, 80, 50, blue)
    }

    @Test
    fun cropShowsOnlyThePart() {
        val bmp = render(project(image(crop = ImageCrop(0.5f, 0f, 1f, 1f))))
        assertPixel(bmp, 5, 50, blue)
        assertPixel(bmp, 95, 50, blue)
    }

    @Test
    fun flipMirrors() {
        val bmp = render(project(image(flipX = true)))
        assertPixel(bmp, 20, 50, blue)
        assertPixel(bmp, 80, 50, red)
    }

    @Test
    fun masksClipTheOutline() {
        val ellipse = render(project(image(mask = MaskShape.ELLIPSE)))
        assertPixel(ellipse, 3, 3, Color.White.argb)
        assertPixel(ellipse, 20, 50, red)
        val hex = render(project(image(mask = MaskShape.HEXAGON)))
        assertPixel(hex, 3, 3, Color.White.argb)
        assertPixel(hex, 3, 50, red)
        val arch = render(project(image(mask = MaskShape.ARCH)))
        assertPixel(arch, 3, 3, Color.White.argb)
        assertPixel(arch, 3, 97, red)
    }

    @Test
    fun adjustmentsChangeColor() {
        val bright = render(project(image(adjust = Adjustments(brightness = 0.5f))))
        assertPixel(bright, 20, 50, 0xFFFF3030.toInt(), tolerance = 3) // +48 on each channel, red clamps
        val gray = render(project(image(adjust = Adjustments(saturation = -1f))))
        val p = gray.getPixel(20, 50)
        assertEquals(p shr 16 and 0xFF, p shr 8 and 0xFF, "desaturated red should be gray")
    }

    @Test
    fun missingPhotoShowsPlaceholder() {
        val bmp = render(project(image()), images = null)
        assertPixel(bmp, 50, 50, 0xFFD9DADF.toInt())
    }

    @Test
    fun imageBackgroundCoversArtboard() {
        val bmp = render(project(background = Fill.ImageFill("a", ImageFit.COVER)))
        assertPixel(bmp, 20, 50, red)
        assertPixel(bmp, 80, 50, blue)
    }

    @Test
    fun syncSourceDecodesFromDiskAtReducedSize() {
        val dir = tmp.newFolder("assets")
        File(dir, "a.png").outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val info = assertNotNull(ImageDecoding.probe(File(dir, "a.png")))
        assertEquals(100, info.width)
        assertEquals(4, ImageDecoding.sampleSize(4000, 3000, 900, 700))
        assertEquals(1, ImageDecoding.sampleSize(100, 100, 100, 100))
        val small = assertNotNull(SyncImageSource(dir).bitmap(asset, 40, 40))
        assertEquals(50, small.width) // 100 / 2 still covers 40
        assertPixel(render(project(image()), SyncImageSource(dir)), 80, 50, blue)
    }

    @Test
    fun previewsAreCappedForHugePhotos() {
        // A 50 MP phone photo shown large must not be decoded at full size (about 200 MB).
        val sample = ImageDecoding.sampleSize(8160, 6120, 8160, 6120, ImageDecoding.PREVIEW_MAX_PIXELS)
        assertEquals(4, sample)
        assertTrue((8160L / sample) * (6120L / sample) <= ImageDecoding.PREVIEW_MAX_PIXELS)
        // Small requests are unaffected by the cap.
        assertEquals(8, ImageDecoding.sampleSize(8160, 6120, 900, 700, ImageDecoding.PREVIEW_MAX_PIXELS))
    }

    @Test
    fun evenA200MegapixelPhotoExportsWithinTheCap() {
        // Export asks for full size; a 200 MP photo still decodes at no more than 16 MP.
        val sample = ImageDecoding.sampleSize(16320, 12240, 16320, 12240, ImageDecoding.FULL_MAX_PIXELS)
        assertTrue((16320L / sample) * (12240L / sample) <= ImageDecoding.FULL_MAX_PIXELS, "sample $sample")
        assertTrue(ImageDecoding.sampleSize(16320, 12240, 1080, 1350, ImageDecoding.PREVIEW_MAX_PIXELS) >= 8)
    }

    @Test
    fun unreadablePhotoIsNotRetriedForever() {
        val dir = tmp.newFolder("empty")
        val cache = AsyncImageCache(dir, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()))
        repeat(3) {
            assertNull(cache.bitmap(asset, 40, 40)) // file is missing
            Thread.sleep(200)
        }
        assertEquals(0, cache.version.value) // no redraw loop
    }
}
