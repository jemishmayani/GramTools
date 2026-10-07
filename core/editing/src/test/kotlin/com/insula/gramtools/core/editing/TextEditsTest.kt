package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextEditsTest {
    /** Fake layout: one line per 10 characters, each line size × lineHeight tall. */
    private val measure = TextHeight { n ->
        val lines = (n.text.length + 9) / 10
        maxOf(1, lines) * n.style.size * n.style.lineHeight
    }

    private fun projectWith(t: TextNode) = project(listOf(t))

    @Test
    fun newTextIsMeasured() {
        val t = TextEdits.newText(Vec2(540f, 540f), 700f, 50f, measure, id = "t")
        assertEquals(TextEdits.DEFAULT_TEXT, t.text)
        assertClose(60f, t.size.height) // "Your text" = 1 line × 50 × 1.2
    }

    @Test
    fun typingGrowsDownwardKeepingTheTop() {
        val p = projectWith(TextEdits.newText(Vec2(500f, 500f), 400f, 50f, measure, id = "t"))
        val top = p.artboardBounds("t")!!.top
        val q = TextEdits.setText("t", "x".repeat(25), measure).apply(p) // 3 lines
        assertClose(180f, q.findNode("t")!!.size.height)
        assertClose(top, q.artboardBounds("t")!!.top)
    }

    @Test
    fun styleChangesRemeasureAndUnchangedStylesAreNoOps() {
        val p = projectWith(TextEdits.newText(Vec2(500f, 500f), 400f, 50f, measure, id = "t"))
        val bigger = TextEdits.setStyle(listOf("t"), measure) { it.copy(size = 100f) }.apply(p)
        assertClose(120f, bigger.findNode("t")!!.size.height)
        assertSame(p, TextEdits.setStyle(listOf("t"), measure) { it }.apply(p))
        val centered = TextEdits.setStyle(listOf("t"), measure) { it.copy(align = TextAlign.END) }.apply(p)
        assertEquals(TextAlign.END, (centered.findNode("t") as TextNode).style.align)
    }

    @Test
    fun sideHandleChangesWidthCornerScalesText() {
        val t = TextEdits.newText(Vec2(500f, 500f), 400f, 50f, measure, id = "t") // x 300..700
        val wider = TextEdits.resizedText(t, Affine.Identity, Handle.RIGHT, Vec2(900f, 500f), measure)
        assertClose(600f, wider.size.width)
        assertClose(50f, wider.style.size) // letters unchanged
        val scaled = TextEdits.resizedText(t, Affine.Identity, Handle.BOTTOM_RIGHT, Vec2(1100f, 590f), measure)
        assertClose(2f, scaled.size.width / t.size.width, 0.05f)
        assertClose(100f, scaled.style.size, 2f) // text doubled with the box
        assertSame(t, TextEdits.resizedText(t, Affine.Identity, Handle.BOTTOM, Vec2(500f, 900f), measure))
    }

    @Test
    fun shapeBecomesATextBoxKeepingItsLook() {
        val shape = rect("s", 500f, 500f, 400f, 200f, rotation = 10f, corner = 30f)
            .copy(fill = com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color.fromHex("#FF1E3A8A")))
        val q = TextEdits.shapeToText("s", measure).apply(project(listOf(shape)))
        val t = q.findNode("s") as TextNode
        assertEquals(TextEdits.DEFAULT_TEXT, t.text)
        assertEquals(10f, t.transform.rotation.value)
        assertClose(500f, t.transform.position.value.x) // same center
        val bg = t.style.background!!
        assertEquals(com.insula.gramtools.core.model.Color.fromHex("#FF1E3A8A"), bg.color)
        assertClose(30f, bg.cornerRadius)
        // By default the box keeps the shape's exact size, whatever the text length.
        assertTrue(bg.keepSize)
        assertClose(400f, t.size.width)
        assertClose(200f, t.size.height)
        val longer = TextEdits.setText("s", "x".repeat(3), measure).apply(q).findNode("s") as TextNode
        assertClose(200f, longer.size.height) // short text: no shrinking
        // White text on dark blue.
        assertEquals(com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color.White), t.style.fill)
    }

    @Test
    fun shapeBorderShadowAndOvalStayOnTheBox() {
        val border = com.insula.gramtools.core.model.Border(6f, com.insula.gramtools.core.model.Color.White)
        val shadow = com.insula.gramtools.core.model.Shadow(com.insula.gramtools.core.model.Color.fromHex("#66000000"))
        val shape = rect("s", 500f, 500f, 400f, 200f).copy(
            shape = com.insula.gramtools.core.model.ShapeType.ELLIPSE, border = border, shadow = shadow,
        )
        val t = TextEdits.shapeToText("s", measure).apply(project(listOf(shape))).findNode("s") as TextNode
        val bg = t.style.background!!
        assertEquals(border, bg.border)
        assertEquals(shadow, bg.shadow)
        assertTrue(bg.ellipse)
        assertEquals(null, t.style.shadow) // the letters themselves get no shadow
        val noBorder = TextEdits.updateBox(listOf("s"), { it.copy(border = null) }).apply(project(listOf(t))).findNode("s") as TextNode
        assertEquals(null, noBorder.style.background!!.border)
    }

    @Test
    fun boxCanSwitchBetweenFixedAndFitToText() {
        val shape = rect("s", 500f, 500f, 400f, 200f)
        val fixed = TextEdits.shapeToText("s", measure).apply(project(listOf(shape)))
        val fitted = TextEdits.setBoxSizeKept(listOf("s"), false, measure).apply(fixed).findNode("s") as TextNode
        assertTrue(!fitted.style.background!!.keepSize && fitted.autoHeight)
        assertTrue(fitted.size.width < 400f) // the padding moved outside the text
        val back = TextEdits.setBoxSizeKept(listOf("s"), true, measure).apply(project(listOf(fitted))).findNode("s") as TextNode
        assertTrue(back.style.background!!.keepSize && !back.autoHeight)
        assertClose(400f, back.size.width, 0.5f) // same box as before
    }

    @Test
    fun fixedBoxResizesLikeAShapeWithoutScalingLetters() {
        val t = TextEdits.shapeToText("s", measure).apply(project(listOf(rect("s", 500f, 500f, 400f, 200f)))).findNode("s") as TextNode
        val taller = TextEdits.resizedText(t, Affine.Identity, Handle.BOTTOM, Vec2(500f, 700f), measure)
        assertClose(300f, taller.size.height) // bottom edge followed the finger (top stays at 400)
        assertEquals(t.style.size, taller.style.size)
    }
}
