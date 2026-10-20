package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ArrowHead
import com.insula.gramtools.core.model.ArrowStyle
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.BlurEffect
import com.insula.gramtools.core.model.BlurType
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.HeadStyle
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LineStyle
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
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextFormat
import com.insula.gramtools.core.model.TextMark
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * Draws awkward designs (tiny and huge sizes, empty text, odd arrows, every mask and head shape,
 * missing photos, out-of-range highlights) and checks nothing throws, in the editor (interactive)
 * and for thumbnails/export.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RenderRobustnessTest {
    private val gradient = Fill.LinearGradient(listOf(GradientStop(0f, Color.Black), GradientStop(1f, Color.White)), angleDegrees = 33f)
    private val radial = Fill.RadialGradient(listOf(GradientStop(0f, Color.Black), GradientStop(0.5f, Color.White), GradientStop(1f, Color.Black)))

    private fun at(x: Float, y: Float, rotation: Float = 0f) = Transform(position = Animatable(Vec2(x, y)), rotation = Animatable(rotation))

    private fun nodes(): List<Node> {
        val out = mutableListOf<Node>()
        var i = 0
        fun id() = "n${i++}"
        // Arrows: every head on both ends, hollow or not, own colors, all line styles, odd paths.
        ArrowHead.entries.forEach { head ->
            listOf(false, true).forEach { hollow ->
                out += ShapeNode(
                    id = id(), size = Size(200f, 60f), transform = at(300f, 300f, 20f), shape = ShapeType.ARROW, fill = gradient,
                    arrow = ArrowStyle(
                        start = HeadStyle(head, size = 4f, width = 0.3f, hollow = hollow, angle = 45f, fill = radial),
                        end = HeadStyle(head, size = 9f, width = 2.5f, hollow = !hollow),
                        line = LineStyle.entries[i % 3], curve = if (i % 2 == 0) 0.7f else 0f, thickness = 12f,
                    ),
                )
            }
        }
        listOf(
            emptyList(), listOf(Vec2(0.5f, 0.5f), Vec2(0.5f, 0.5f)), // a path of zero length
            listOf(Vec2(0f, 0f), Vec2(1f, 1f), Vec2(0f, 1f), Vec2(1f, 0f), Vec2(0.5f, 0.5f)),
            listOf(Vec2(-2f, 3f), Vec2(5f, -1f)), // points outside the box
        ).forEach { pts ->
            out += ShapeNode(id = id(), size = Size(150f, 0.5f), transform = at(200f, 500f), shape = ShapeType.ARROW, fill = Fill.Solid(Color.Black),
                arrow = ArrowStyle(custom = true, points = pts, smoothness = 1f, thickness = 0.1f))
        }
        // Text: empty, very long, tiny and huge, fixed boxes with absurd padding, curves, odd ranges.
        listOf("", "x", "A long sentence that will need to wrap across many lines in a small box ".repeat(6), "\n\n\n").forEach { text ->
            listOf(TextBackground(Color.White, padding = 5000f, keepSize = true, ellipse = true,
                border = Border(8f, Color.Black, BorderPosition.OUTSIDE), shadow = Shadow(Color.Black, blur = 30f)),
                TextBackground(Color.White, padding = 20f), null).forEach { bg ->
                listOf(0f, 0.8f).forEach { curve ->
                    out += TextNode(
                        id = id(), size = Size(if (i % 3 == 0) 0.5f else 300f, 100f), transform = at(400f, 400f, -30f),
                        text = text, style = TypeStyle(size = if (i % 2 == 0) 4f else 400f, curve = curve, background = bg, shadow = Shadow(Color.Black, blur = 10f)),
                        autoHeight = bg?.keepSize != true,
                        marks = listOf(TextMark(start = -4, end = 999), TextMark(start = 3, end = 2)),
                        formats = listOf(TextFormat(start = 0, end = 999, bold = true, underline = true, strike = true), TextFormat(start = 50, end = 10, italic = true)),
                    )
                }
            }
        }
        // Photos: every mask, square or not, missing files, unknown sizes, all blurs, flips.
        MaskShape.entries.forEach { mask ->
            listOf(false, true).forEach { square ->
                out += ImageNode(
                    id = id(), size = Size(if (square) 300f else 0.01f, 200f), transform = at(500f, 500f, 10f),
                    assetId = if (i % 2 == 0) "photo" else "missing", mask = mask, maskSquare = square, cornerRadius = 9999f,
                    flipX = square, flipY = !square, crop = ImageCrop(0.2f, 0.1f, 1.0005f, 0.9f),
                    border = Border(5f, Color.Black), shadow = Shadow(Color.Black, blur = 0f),
                    blur = BlurEffect(BlurType.entries[i % BlurType.entries.size], amount = 20f, focusSize = 1f),
                    placeholder = i % 3 == 0,
                )
            }
        }
        // A group inside a group, scaled to almost nothing.
        out += GroupNode(
            id = id(), size = Size(100f, 100f),
            transform = Transform(position = Animatable(Vec2(100f, 100f)), scale = Animatable(Vec2(0.001f, 3f))),
            children = listOf(GroupNode(id = id(), size = Size(0f, 0f), transform = at(0f, 0f), children = listOf(
                ShapeNode(id = id(), size = Size(10f, 10f), transform = at(5f, 5f), shape = ShapeType.ELLIPSE, fill = radial, shadow = Shadow(Color.Black, blur = 80f)),
            ))),
        )
        return out
    }

    private fun project(layers: List<Node>, slides: Int) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = if (slides > 1) ProjectKind.CAROUSEL else ProjectKind.POST,
        slideSize = PixelSize(1080, 1350), slides = List(slides) { Slide("s$it") }, background = radial,
        layers = layers, assets = mapOf("photo" to Asset("photo", AssetType.IMAGE, "none.jpg", "x", 0, 0)),
    )

    private val photo = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
    private val images = object : ImageSource {
        override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int) = photo
    }

    @Test
    fun awkwardDesignsDrawWithoutErrors() {
        val p = project(nodes(), slides = 3)
        listOf(true, false).forEach { interactive ->
            listOf(images, null).forEach { source ->
                val bmp = Bitmap.createBitmap(540, 225, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.scale(0.5f / 3f, 0.5f / 3f)
                DocumentRenderer().apply { this.images = source }.render(c, p, p.artboardRect(), interactive = interactive)
            }
        }
    }

    @Test
    fun carouselThumbnailsOfAwkwardDesigns() {
        Thumbnails.render(project(nodes(), slides = 3), images = images)
        Thumbnails.render(project(emptyList(), slides = 2))
    }
}
