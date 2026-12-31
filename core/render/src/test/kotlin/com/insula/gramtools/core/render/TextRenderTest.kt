package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextHighlight
import com.insula.gramtools.core.model.TextNode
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TextRenderTest {
    private val red = Color.fromHex("#FFFF0000")
    private val blue = Color.fromHex("#FF0000FF")

    private fun text(
        s: String,
        style: TypeStyle = TypeStyle(size = 20f, fill = Fill.Solid(red), align = TextAlign.START),
        width: Float = 180f,
        height: Float = 120f,
    ) = TextNode(
        id = "t", text = s, style = style, size = Size(width, height),
        transform = Transform(position = Animatable(Vec2(10f + width / 2f, 10f + height / 2f))),
    )

    private fun render(node: TextNode, fonts: TypefaceSource? = null): Bitmap {
        val p = Project(
            id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST,
            slideSize = PixelSize(200, 140), slides = listOf(Slide("s")), background = Fill.Solid(Color.White),
            layers = listOf(node),
        )
        val bmp = Bitmap.createBitmap(200, 140, Bitmap.Config.ARGB_8888)
        DocumentRenderer().apply { this.fonts = fonts }.render(Canvas(bmp), p, p.artboardRect())
        return bmp
    }

    /** Pixels that are clearly the given hue, within a region. */
    private fun count(b: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, test: (Int) -> Boolean): Int {
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if (test(b.getPixel(x, y))) n++
        return n
    }

    private fun isRed(p: Int) = (p shr 16 and 0xFF) > 180 && (p shr 8 and 0xFF) < 90 && (p and 0xFF) < 90
    private fun isBlue(p: Int) = (p and 0xFF) > 180 && (p shr 16 and 0xFF) < 90
    private fun isYellow(p: Int) = (p shr 16 and 0xFF) > 200 && (p shr 8 and 0xFF) > 180 && (p and 0xFF) < 80

    @Test
    fun alignmentPlacesInkOnTheRightSide() {
        val start = render(text("MM"))
        val end = render(text("MM", TypeStyle(size = 20f, fill = Fill.Solid(red), align = TextAlign.END)))
        assertTrue(count(start, 10, 10, 60, 40, ::isRed) > 20)
        assertEquals(0, count(start, 140, 10, 190, 40, ::isRed))
        assertTrue(count(end, 140, 10, 190, 40, ::isRed) > 20)
        assertEquals(0, count(end, 10, 10, 60, 40, ::isRed))
    }

    @Test
    fun longTextWrapsToTheNextLine() {
        val one = render(text("MMM"))
        val two = render(text("MMMMMM MMMMMM MMMMMM", width = 120f))
        assertEquals(0, count(one, 10, 40, 190, 70, ::isRed)) // nothing on line 2
        assertTrue(count(two, 10, 40, 130, 70, ::isRed) > 20) // wrapped onto line 2
    }

    @Test
    fun measuredHeightFollowsLinesAndLineHeight() {
        val style = TypeStyle(size = 20f, lineHeight = 1.5f)
        val one = TextMeasurer(null).height(text("Hello", style))
        val three = TextMeasurer(null).height(text("A\nB\nC", style))
        assertTrue(three > one * 2.5f && three < one * 3.5f, "three lines: $three, one line: $one")
        assertTrue(three in 75f..105f, "about 3 × 30 px, was $three")
    }

    @Test
    fun outlineBackgroundAndHighlightAreDrawn() {
        val outlined = render(text("MM", TypeStyle(size = 30f, fill = Fill.Solid(red), align = TextAlign.START,
            stroke = Border(3f, blue, BorderPosition.OUTSIDE))))
        assertTrue(count(outlined, 10, 10, 80, 50, ::isBlue) > 20, "outline")

        val boxed = render(text("MM", TypeStyle(size = 20f, fill = Fill.Solid(red), align = TextAlign.START,
            background = TextBackground(blue, padding = 6f, cornerRadius = 0f))))
        assertTrue(isBlue(boxed.getPixel(12, 12)), "background box around the text")

        val marked = render(text("MM", TypeStyle(size = 20f, fill = Fill.Solid(red), align = TextAlign.START,
            highlight = TextHighlight(Color.fromHex("#FFFFE000"), padding = 4f))))
        assertTrue(count(marked, 8, 10, 70, 35, ::isYellow) > 20, "highlight behind the line")
    }

    @Test
    fun gradientRunsAcrossTheTextBox() {
        val b = render(text("MMMMMMMM", TypeStyle(size = 24f, align = TextAlign.START,
            fill = Fill.LinearGradient(listOf(GradientStop(0f, red), GradientStop(1f, blue)), 0f))))
        assertTrue(count(b, 10, 10, 50, 45, ::isRed) > count(b, 10, 10, 50, 45, ::isBlue))
        assertTrue(count(b, 120, 10, 190, 45, ::isBlue) > count(b, 120, 10, 190, 45, ::isRed))
    }

    @Test
    fun curvedTextArches() {
        fun topInk(b: Bitmap, x0: Int, x1: Int): Int {
            for (y in 0 until b.height) for (x in x0 until x1) if (isRed(b.getPixel(x, y))) return y
            return Int.MAX_VALUE
        }
        val up = render(text("MMMMMMMMMM", TypeStyle(size = 16f, fill = Fill.Solid(red), curve = 0.6f)))
        // Arching upward: the middle sits higher (smaller y) than the ends.
        assertTrue(topInk(up, 90, 110) < topInk(up, 20, 40), "middle higher than the left end")
    }

    @Test
    fun missingFontFallsBackAndStillDraws() {
        val b = render(text("MM", TypeStyle(size = 20f, fill = Fill.Solid(red), align = TextAlign.START,
            font = FontRef(family = "does-not-exist"))), fonts = TypefaceSource { null })
        assertTrue(count(b, 10, 10, 60, 40, ::isRed) > 20)
    }

    /** A shadow falls from the letters as they are: bold and italic words are wider and slanted. */
    @Test
    fun theShadowFollowsBoldAndItalicWords() {
        fun shadowed(on: Boolean) = text(
            "Hello wide world",
            TypeStyle(
                size = 20f, align = TextAlign.START, fill = Fill.Solid(if (on) Color.fromHex("#00000000") else red),
                shadow = if (on) com.insula.gramtools.core.model.Shadow(red, blur = 0f, offset = Vec2(0f, 0f)) else null,
            ),
        ).copy(formats = listOf(com.insula.gramtools.core.model.TextFormat(start = 0, end = 10, bold = true, italic = true)))
        val letters = render(shadowed(false))
        val shadow = render(shadowed(true))
        fun right(b: Bitmap): Int = (0 until b.width).last { x -> (0 until b.height).any { y -> isRed(b.getPixel(x, y)) } }
        val apart = kotlin.math.abs(right(letters) - right(shadow))
        assertTrue(apart <= 2, "the shadow ends $apart pixels from the words")
    }
}
