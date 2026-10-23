package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TextSplit
import com.insula.gramtools.core.model.Timeline
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import android.graphics.Color as AColor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AnimationRenderTest {
    private fun project(vararg layers: Node, length: Long = 2000) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.STORY,
        slideSize = PixelSize(100, 100), slides = listOf(Slide("s")), background = Fill.Solid(Color.White),
        layers = layers.toList(), timeline = Timeline(durationMs = length),
    )

    private fun box(x: Float, y: Float, w: Float, h: Float, a: LayerAnimation?) = ShapeNode(
        id = "b", size = Size(w, h), transform = Transform(position = Animatable(Vec2(x, y))), fill = Fill.Solid(Color.Black), animation = a,
    )

    private fun draw(p: Project, t: Long, animate: Boolean = true): Bitmap {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        DocumentRenderer().render(Canvas(bmp), p, p.artboardRect(), timeMs = t, animate = animate)
        return bmp
    }

    private fun Bitmap.dark(x: Int, y: Int) = AColor.red(getPixel(x, y)) < 100
    private fun Bitmap.darkCount() = (0 until width).sumOf { x -> (0 until height).count { y -> dark(x, y) } }
    private fun same(a: Bitmap, b: Bitmap) = a.sameAs(b)

    @Test
    fun editingShowsEveryLayerAtRest() {
        val p = project(box(50f, 50f, 40f, 40f, LayerAnimation(enter = Motion("fade", durationMs = 500))))
        assertTrue(draw(p, 0, animate = false).dark(50, 50))
        assertTrue(!draw(p, 0).dark(50, 50), "playing: not in yet at the start")
        // A design without any animation draws exactly the same whether playing or not.
        val plain = project(box(50f, 50f, 40f, 40f, null))
        assertTrue(same(draw(plain, 700), draw(plain, 700, animate = false)))
    }

    @Test
    fun afterItsEntranceALayerLooksExactlyAsAtRest() {
        for (preset in listOf("fade", "rise", "pop", "spin", "wipe", "blur", "bounce", "grow")) {
            val p = project(box(50f, 50f, 40f, 40f, LayerAnimation(enter = Motion(preset, durationMs = 500))))
            assertTrue(same(draw(p, 1000), draw(p, 1000, animate = false)), preset)
        }
    }

    @Test
    fun aWipeShowsThePartTheEdgeHasPassed() {
        val p = project(box(50f, 50f, 100f, 100f, LayerAnimation(enter = Motion("wipe", durationMs = 1000, easing = Easing.LINEAR, direction = MotionDirection.RIGHT))))
        val half = draw(p, 500)
        assertTrue(half.dark(25, 50))
        assertTrue(!half.dark(75, 50))
    }

    @Test
    fun riseComesFromBelow() {
        val p = project(box(50f, 50f, 20f, 20f, LayerAnimation(enter = Motion("rise", durationMs = 1000, easing = Easing.LINEAR, strength = 2f))))
        val half = draw(p, 500)
        assertTrue(!half.dark(50, 44), "the top has not arrived yet")
        assertTrue(half.dark(50, 64), "it is lower than at rest")
    }

    @Test
    fun layersShowOnlyInTheirTimeOnScreen() {
        val p = project(box(50f, 50f, 40f, 40f, LayerAnimation(startMs = 1000, endMs = 1500)))
        assertTrue(!draw(p, 500).dark(50, 50))
        assertTrue(draw(p, 1200).dark(50, 50))
        assertTrue(!draw(p, 1600).dark(50, 50))
    }

    @Test
    fun typewriterRevealsTheTextLetterByLetter() {
        val text = TextNode(
            id = "t", text = "HELLO WORLD", size = Size(90f, 30f),
            transform = Transform(position = Animatable(Vec2(50f, 50f))),
            style = TypeStyle(size = 14f, fill = Fill.Solid(Color.Black)),
            animation = LayerAnimation(enter = Motion("typewriter", durationMs = 1000, easing = Easing.LINEAR, stagger = 0f)),
        )
        val p = project(text)
        val rest = draw(p, 0, animate = false).darkCount()
        val start = draw(p, 0).darkCount()
        val half = draw(p, 500).darkCount()
        val end = draw(p, 1500)
        assertEquals(0, start)
        assertTrue(half in 1 until rest, "half typed: $half of $rest")
        assertTrue(same(end, draw(p, 1500, animate = false)), "fully typed = at rest")
    }

    @Test
    fun wordsRiseOneAfterAnotherAndLand() {
        val text = TextNode(
            id = "t", text = "ONE TWO THREE", size = Size(90f, 30f),
            transform = Transform(position = Animatable(Vec2(50f, 50f))),
            style = TypeStyle(size = 14f, fill = Fill.Solid(Color.Black)),
            animation = LayerAnimation(enter = Motion("rise", durationMs = 900, by = TextSplit.WORD)),
        )
        val p = project(text)
        assertTrue(!same(draw(p, 300), draw(p, 300, animate = false)))
        assertTrue(same(draw(p, 1200), draw(p, 1200, animate = false)))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TextPieceRenderTest {
    private fun project(vararg layers: Node) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.STORY,
        slideSize = PixelSize(200, 200), slides = listOf(Slide("s")), background = Fill.Solid(Color.White),
        layers = layers.toList(), timeline = Timeline(durationMs = 3000),
    )

    private fun draw(p: Project, t: Long, animate: Boolean = true): Bitmap {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        DocumentRenderer().render(Canvas(bmp), p, p.artboardRect(), timeMs = t, animate = animate)
        return bmp
    }

    private fun differing(a: Bitmap, b: Bitmap): Int {
        var n = 0
        for (x in 0 until a.width) for (y in 0 until a.height) {
            val pa = a.getPixel(x, y)
            val pb = b.getPixel(x, y)
            if (kotlin.math.abs(AColor.red(pa) - AColor.red(pb)) > 40) n++
        }
        return n
    }

    /** Tall letters on tight lines: every piece shown at rest looks like the whole text (no letter cut). */
    @Test
    fun piecesAreNeverCutEvenOnTightLines() {
        for (split in TextSplit.entries) {
            val text = TextNode(
                id = "t", text = "THE GOAT\nSALE", size = Size(180f, 120f),
                transform = Transform(position = Animatable(Vec2(100f, 100f))),
                style = TypeStyle(size = 48f, lineHeight = 0.8f, fill = Fill.Solid(Color.Black), background = com.insula.gramtools.core.model.TextBackground(Color.fromHex("#FFFFCC00"))),
                // Nothing moves or fades: the pieces are drawn one by one exactly where they rest.
                animation = LayerAnimation(enter = Motion("rise", durationMs = 1000, by = split, strength = 0f, easing = Easing.LINEAR, stagger = 1f)),
            )
            val p = project(text)
            val pieces = draw(p, 900)
            val whole = draw(p, 900, animate = false)
            assertTrue(differing(pieces, whole) < 60, "$split: ${differing(pieces, whole)} pixels differ")
        }
    }
}
