package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Keyframe
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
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
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import android.graphics.Color as AColor
import com.insula.gramtools.core.model.Rect as ArtRect

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DocumentRendererTest {
    @get:Rule val tmp = TemporaryFolder()

    private val white = Color.White
    private val black = Color.Black
    private val red = Color.fromHex("#FFFF0000")
    private val blue = Color.fromHex("#FF0000FF")

    // --- Helpers ---

    private fun project(
        layers: List<Node> = emptyList(),
        background: Fill = Fill.Solid(white),
        slides: Int = 1,
        size: PixelSize = PixelSize(100, 100),
    ) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0,
        kind = if (slides > 1) ProjectKind.CAROUSEL else ProjectKind.POST,
        slideSize = size,
        slides = List(slides) { Slide("s$it") },
        background = background,
        layers = layers,
    )

    private fun shape(
        x: Float, y: Float, w: Float, h: Float,
        color: Color = black,
        type: ShapeType = ShapeType.RECT,
        id: String = "n",
        rotation: Float = 0f,
        scale: Float = 1f,
        opacity: Float = 1f,
        hidden: Boolean = false,
        position: Animatable<Vec2>? = null,
    ) = ShapeNode(
        id = id, size = Size(w, h), shape = type, hidden = hidden,
        transform = Transform(
            position = position ?: Animatable(Vec2(x, y)),
            rotation = Animatable(rotation),
            scale = Animatable(Vec2(scale, scale)),
        ),
        opacity = Animatable(opacity),
        fill = Fill.Solid(color),
    )

    private fun render(p: Project, region: ArtRect = p.artboardRect(), timeMs: Long = 0): Bitmap {
        val bmp = Bitmap.createBitmap(region.width.roundToInt(), region.height.roundToInt(), Bitmap.Config.ARGB_8888)
        DocumentRenderer().render(Canvas(bmp), p, region, timeMs)
        return bmp
    }

    private fun assertPixel(bmp: Bitmap, x: Int, y: Int, expected: Color, tolerance: Int = 3) {
        val actual = bmp.getPixel(x, y)
        val e = expected.argb
        val ok = listOf(24, 16, 8, 0).all { shift -> abs((actual shr shift and 0xFF) - (e shr shift and 0xFF)) <= tolerance }
        assertTrue(ok, "Pixel ($x,$y) was ${"#%08X".format(actual)}, expected ${expected.toHex()}")
    }

    // --- Tests ---

    @Test
    fun solidBackgroundFillsArtboard() {
        val bmp = render(project(background = Fill.Solid(red)))
        assertPixel(bmp, 0, 0, red)
        assertPixel(bmp, 99, 99, red)
    }

    @Test
    fun rectangleIsDrawnAtPivotPosition() {
        // Centre pivot at (50,50), 20x20 → covers 40..60.
        val bmp = render(project(listOf(shape(50f, 50f, 20f, 20f))))
        assertPixel(bmp, 50, 50, black)
        assertPixel(bmp, 42, 42, black)
        assertPixel(bmp, 35, 50, white)
        assertPixel(bmp, 65, 50, white)
    }

    @Test
    fun ellipseLeavesCornersEmpty() {
        val bmp = render(project(listOf(shape(50f, 50f, 60f, 60f, type = ShapeType.ELLIPSE))))
        assertPixel(bmp, 50, 50, black)
        assertPixel(bmp, 22, 22, white) // inside the bounding box, outside the circle
    }

    @Test
    fun hiddenAndTransparentNodesAreNotDrawn() {
        val bmp = render(project(listOf(
            shape(50f, 50f, 20f, 20f, hidden = true),
            shape(50f, 50f, 20f, 20f, opacity = 0f, id = "m"),
        )))
        assertPixel(bmp, 50, 50, white)
    }

    @Test
    fun rotationTurnsAroundPivot() {
        // A wide bar rotated 90° becomes tall.
        val bmp = render(project(listOf(shape(50f, 50f, 80f, 10f, rotation = 90f))))
        assertPixel(bmp, 50, 15, black)
        assertPixel(bmp, 15, 50, white)
    }

    @Test
    fun scaleGrowsAroundPivot() {
        val bmp = render(project(listOf(shape(50f, 50f, 20f, 20f, scale = 2f)))) // 30..70
        assertPixel(bmp, 33, 33, black)
        assertPixel(bmp, 25, 50, white)
    }

    @Test
    fun opacityBlendsWithBackground() {
        val bmp = render(project(listOf(shape(50f, 50f, 40f, 40f, opacity = 0.5f))))
        assertPixel(bmp, 50, 50, Color.fromHex("#FF808080"), tolerance = 2)
    }

    @Test
    fun groupChildrenAreRelativeAndShareOpacity() {
        val group = GroupNode(
            id = "g", size = Size(40f, 40f),
            transform = Transform(position = Animatable(Vec2(50f, 50f))), // group spans 30..70
            opacity = Animatable(0.5f),
            children = listOf(
                shape(10f, 10f, 20f, 20f, id = "a"), // group-local 0..20 → artboard 30..50
                shape(15f, 15f, 20f, 20f, id = "b"), // overlaps "a"
            ),
        )
        val bmp = render(project(listOf(group)))
        assertPixel(bmp, 32, 32, Color.fromHex("#FF808080"), 2)
        // Overlap is NOT darker: the group fades as one image.
        assertPixel(bmp, 42, 42, Color.fromHex("#FF808080"), 2)
        assertPixel(bmp, 60, 60, white)
    }

    @Test
    fun linearGradientFollowsAngle() {
        val stops = listOf(GradientStop(0f, red), GradientStop(1f, blue))
        val horizontal = render(project(background = Fill.LinearGradient(stops, 0f)))
        assertPixel(horizontal, 0, 50, red, 8)
        assertPixel(horizontal, 99, 50, blue, 8)

        val vertical = render(project(background = Fill.LinearGradient(stops, 90f)))
        assertPixel(vertical, 50, 0, red, 8)
        assertPixel(vertical, 50, 99, blue, 8)
    }

    @Test
    fun radialGradientStartsAtCenter() {
        val bmp = render(project(background = Fill.RadialGradient(
            listOf(GradientStop(0f, red), GradientStop(1f, blue)), radius = 0.5f,
        )))
        assertPixel(bmp, 50, 50, red, 8)
        assertPixel(bmp, 0, 0, blue, 8)
    }

    @Test
    fun carouselSlidesAreSlicesOfOneArtboard() {
        // A bar centred on the boundary between slide 0 and slide 1.
        val p = project(listOf(shape(100f, 50f, 40f, 20f)), slides = 3)
        val slide0 = render(p, p.slideRect(0))
        val slide1 = render(p, p.slideRect(1))
        val slide2 = render(p, p.slideRect(2))
        assertPixel(slide0, 90, 50, black)
        assertPixel(slide0, 70, 50, white)
        assertPixel(slide1, 10, 50, black)
        assertPixel(slide1, 30, 50, white)
        assertPixel(slide2, 10, 50, white)
    }

    @Test
    fun keyframesAreEvaluatedAtRenderTime() {
        val moving = Animatable(
            Vec2(20f, 50f),
            listOf(Keyframe(0, Vec2(20f, 50f), Easing.LINEAR), Keyframe(1000, Vec2(80f, 50f))),
        )
        val p = project(listOf(shape(0f, 0f, 10f, 10f, position = moving)))
        assertPixel(render(p, timeMs = 0), 20, 50, black)
        assertPixel(render(p, timeMs = 0), 80, 50, white)
        assertPixel(render(p, timeMs = 1000), 80, 50, black)
        assertPixel(render(p, timeMs = 500), 50, 50, black)
    }

    @Test
    fun carouselThumbnailKeepsTheSlideProportionsWithPagesStackedBehind() {
        val p = project(listOf(shape(1620f, 675f, 400f, 400f)), background = Fill.Solid(red), slides = 2, size = PixelSize(1080, 1350))
        val thumb = Thumbnails.render(p)
        // Same proportions as the slide (4:5), the cover and slide 2 stacked inside.
        assertEquals(360, thumb.width)
        assertEquals(450, thumb.height)
        assertPixel(thumb, 180, 225, red) // slide 1: the shape (centered on slide 2) isn't here

        val file = File(tmp.root, "thumb.webp")
        Thumbnails.write(thumb, file)
        val decoded = BitmapFactory.decodeFile(file.path)
        assertEquals(360, decoded.width)
        assertEquals(450, decoded.height)
    }

    @Test
    fun singleSlideThumbnailHasNoPeek() {
        val p = project(emptyList(), background = Fill.Solid(red), slides = 1, size = PixelSize(1080, 1350))
        assertEquals(360, Thumbnails.render(p).width)
    }

    /** Renders a sample carousel to build/test-renders for visual review in CI logs. */
    @Test
    fun writeSampleRenderForReview() {
        val p = project(
            slides = 3, size = PixelSize(1080, 1350),
            background = Fill.LinearGradient(
                listOf(GradientStop(0f, Color.fromHex("#FF1A237E")), GradientStop(1f, Color.fromHex("#FFE91E63"))), 20f,
            ),
            layers = listOf(
                ShapeNode(
                    id = "band", size = Size(1600f, 360f), cornerRadius = 60f,
                    transform = Transform(position = Animatable(Vec2(1080f, 500f))),
                    fill = Fill.Solid(Color.fromHex("#CCFFFFFF")),
                ),
                ShapeNode(
                    id = "sun", size = Size(700f, 700f), shape = ShapeType.ELLIPSE,
                    transform = Transform(position = Animatable(Vec2(2160f, 950f))),
                    fill = Fill.RadialGradient(listOf(GradientStop(0f, Color.fromHex("#FFFFEB3B")), GradientStop(1f, Color.fromHex("#00FF9800")))),
                ),
                GroupNode(
                    id = "g", size = Size(300f, 300f), opacity = Animatable(0.8f),
                    transform = Transform(position = Animatable(Vec2(2900f, 300f)), rotation = Animatable(30f)),
                    children = listOf(
                        shape(150f, 150f, 300f, 300f, color = Color.fromHex("#FF00BCD4"), id = "c1"),
                        shape(150f, 150f, 150f, 150f, color = Color.fromHex("#FF004D40"), id = "c2", type = ShapeType.ELLIPSE),
                    ),
                ),
            ),
        )
        val scale = 0.25f
        val region = p.artboardRect()
        val bmp = Bitmap.createBitmap((region.width * scale).roundToInt(), (region.height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)
        DocumentRenderer().render(canvas, p, region)
        // Slide boundaries are an editor overlay, drawn here only for review.
        // The canvas is already scaled, so draw in artboard pixels.
        val line = android.graphics.Paint().apply { color = AColor.WHITE; strokeWidth = 4f }
        for (i in 1 until p.slides.size) {
            val x = (i * p.slideSize.width).toFloat()
            canvas.drawLine(x, 0f, x, region.height, line)
        }
        val dir = File("build/test-renders").apply { mkdirs() }
        File(dir, "sample-carousel.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
