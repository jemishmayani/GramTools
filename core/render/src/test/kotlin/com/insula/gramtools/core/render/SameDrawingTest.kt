package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Faster ways of drawing must look the same as the straightforward way:
 * - rounded and oval photos, and inside/outside borders, drawn without shape clips;
 * - the editor's cached pictures while dragging (layers below, the moving ones, layers above,
 *   stacked) against drawing the whole design at once.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SameDrawingTest {
    private val photo = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        val p = Paint()
        for (x in 0 until 80) for (y in 0 until 60) { p.color = android.graphics.Color.rgb(x * 3, y * 4, 120); c.drawPoint(x.toFloat(), y.toFloat(), p) }
    }
    private val images = object : ImageSource {
        override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = photo
    }

    private fun at(x: Float, y: Float) = Transform(position = Animatable(Vec2(x, y)))

    private fun project(layers: List<Node>, w: Int = 200, h: Int = 200) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST, slideSize = PixelSize(w, h),
        slides = listOf(Slide("s")), background = Fill.Solid(Color.White), layers = layers,
        assets = mapOf("a" to Asset("a", AssetType.IMAGE, "a.jpg", "a", 80, 60)),
    )

    private fun draw(p: Project, extra: (Canvas) -> Unit = {}): Bitmap {
        val bmp = Bitmap.createBitmap(p.artboardWidth, p.artboardHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        DocumentRenderer().apply { this.images = this@SameDrawingTest.images }.render(c, p, p.artboardRect())
        extra(c)
        return bmp
    }

    /** Fraction of pixels differing by more than [tolerance] in any channel. */
    private fun difference(a: Bitmap, b: Bitmap, tolerance: Int = 24): Float {
        var bad = 0
        for (x in 0 until a.width) for (y in 0 until a.height) {
            val p = a.getPixel(x, y)
            val q = b.getPixel(x, y)
            val d = maxOf(abs((p shr 16 and 255) - (q shr 16 and 255)), abs((p shr 8 and 255) - (q shr 8 and 255)), abs((p and 255) - (q and 255)), abs((p ushr 24) - (q ushr 24)))
            if (d > tolerance) bad++
        }
        return bad.toFloat() / (a.width * a.height)
    }

    @Test
    fun roundedAndOvalPhotosMatchClippedDrawing() {
        listOf(MaskShape.RECT to 30f, MaskShape.ELLIPSE to 0f).forEach { (mask, corner) ->
            listOf(false, true).forEach { square ->
                val node = ImageNode(id = "i", assetId = "a", size = Size(160f, 120f), transform = at(100f, 100f), mask = mask, cornerRadius = corner, maskSquare = square)
                val fast = draw(project(listOf(node)))
                // Reference: clip to the shape, draw the photo stretched over the frame.
                val ref = draw(project(emptyList())) { c ->
                    c.save()
                    c.translate(20f, 40f)
                    c.clipPath(maskPath(mask, 160f, 120f, corner, Path(), square = square))
                    c.drawBitmap(photo, null, RectF(0f, 0f, 160f, 120f), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                    c.restore()
                }
                val diff = difference(fast, ref)
                assertTrue(diff < 0.01f, "$mask square=$square differs in ${diff * 100}% of pixels")
            }
        }
    }

    @Test
    fun insideAndOutsideBordersMatchClippedDrawing() {
        listOf(MaskShape.RECT to 0f, MaskShape.RECT to 24f, MaskShape.ELLIPSE to 0f).forEach { (mask, corner) ->
            listOf(BorderPosition.INSIDE, BorderPosition.OUTSIDE).forEach { pos ->
                val w = 120f
                val h = if (mask == MaskShape.ELLIPSE) 120f else 90f
                val shape = ShapeNode(
                    id = "s", size = Size(w, h), transform = at(100f, 100f), shape = if (mask == MaskShape.ELLIPSE) ShapeType.ELLIPSE else ShapeType.RECT,
                    fill = Fill.Solid(Color.fromHex("#FF336699")), cornerRadius = corner, border = Border(12f, Color.fromHex("#FFFF8800"), pos),
                )
                val fast = draw(project(listOf(shape)))
                val ref = draw(project(listOf(shape.copy(border = null)))) { c ->
                    c.save()
                    c.translate(100f - w / 2f, 100f - h / 2f)
                    val path = maskPath(mask, w, h, corner, Path())
                    if (pos == BorderPosition.INSIDE) c.clipPath(path) else c.clipOutPath(path)
                    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 24f; color = 0xFFFF8800.toInt() })
                    c.restore()
                }
                val diff = difference(fast, ref)
                assertTrue(diff < 0.01f, "$mask corner=$corner $pos differs in ${diff * 100}% of pixels")
            }
        }
    }

    @Test
    fun cachedPicturesWhileDraggingMatchNormalDrawing() {
        val layers = listOf(
            ShapeNode(id = "a", size = Size(150f, 150f), transform = at(80f, 80f), fill = Fill.LinearGradient(listOf(GradientStop(0f, Color.Black), GradientStop(1f, Color.White)), 45f)),
            ImageNode(id = "b", assetId = "a", size = Size(120f, 90f), transform = at(110f, 100f), cornerRadius = 20f, shadow = Shadow(Color.fromHex("#80000000"), blur = 8f)),
            TextNode(id = "c", size = Size(160f, 40f), transform = at(100f, 120f), text = "Hello", style = TypeStyle(size = 32f)),
            ShapeNode(id = "d", size = Size(60f, 60f), transform = at(150f, 150f), shape = ShapeType.ELLIPSE, fill = Fill.Solid(Color.fromHex("#99FF0000"))),
        )
        val whole = project(layers)
        val full = draw(whole)
        // Moving "b" and "c": the layers below, the moving ones and the ones above, drawn one on the other.
        val clear = Fill.Solid(Color(0))
        val parts = listOf(
            whole.copy(layers = layers.subList(0, 1)),
            whole.copy(layers = layers.subList(1, 3), background = clear),
            whole.copy(layers = layers.subList(3, 4), background = clear),
        )
        val stacked = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val c = Canvas(stacked)
        parts.forEach { part ->
            // Each part is drawn into its own picture first, like the editor's cache.
            val picture = draw(part)
            c.drawBitmap(picture, 0f, 0f, null)
        }
        // Stacking pictures only changes rounding: no pixel is off by more than a few levels.
        val diff = difference(full, stacked, tolerance = 3)
        assertTrue(diff == 0f, "stacked pictures differ in ${diff * 100}% of pixels")
    }
}
