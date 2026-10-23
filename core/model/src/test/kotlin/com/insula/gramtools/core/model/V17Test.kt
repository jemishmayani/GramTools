package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class V17Test {
    private fun at(x: Float, y: Float) = Transform(position = Animatable(Vec2(x, y)))
    private fun cell(id: String) = ImageNode(id = id, size = Size(1f, 1f), transform = at(0f, 0f), assetId = "", placeholder = true)

    /** One big cell on the left, two stacked on the right. */
    private val bigAndTwo = CollageLayout(
        "big-left", columns = listOf(0.6f), rows = listOf(0.5f),
        areas = listOf(CellArea(0, 0, 1, 2), CellArea(1, 0, 2, 1), CellArea(1, 1, 2, 2)),
    )
    private val collage = CollageNode(id = "c", size = Size(1000f, 800f), transform = at(500f, 400f), layout = bigAndTwo, gap = 20f, margin = 40f,
        cells = listOf(cell("a"), cell("b"), cell("c")))

    @Test
    fun cellsFillTheAreaWithEvenGaps() {
        val a = collage.cellFrame(0)
        val b = collage.cellFrame(1)
        val c = collage.cellFrame(2)
        // Margin all round.
        assertEquals(40f, a.left); assertEquals(40f, a.top); assertEquals(760f, a.bottom)
        assertEquals(960f, b.right); assertEquals(40f, b.top); assertEquals(760f, c.bottom)
        // The same gap between every pair of neighbours.
        assertEquals(20f, b.left - a.right, 0.01f)
        assertEquals(20f, c.top - b.bottom, 0.01f)
        // Dividers sit at their fraction of the inner area (920 x 720).
        assertEquals(40f + 0.6f * 920f, (a.right + b.left) / 2f, 0.01f)
        assertEquals(40f + 0.5f * 720f, (b.bottom + c.top) / 2f, 0.01f)
    }

    @Test
    fun laidOutCellsTakeTheirFrames() {
        val laid = collage.laidOutCells()
        laid.forEachIndexed { i, photo ->
            val r = collage.cellFrame(i)
            assertEquals(Size(r.width, r.height), photo.size)
            assertEquals(Vec2(r.left + r.width / 2f, r.top + r.height / 2f), photo.transform.position.value)
        }
        assertEquals(laid, collage.withCellFrames().cells)
        // The collage's corners apply to cells that have none of their own.
        val rounded = collage.copy(cornerRadius = 24f, cells = collage.cells.mapIndexed { i, c -> if (i == 1) c.copy(cornerRadius = 8f) else c })
        assertEquals(24f, rounded.cellForDrawing(0).cornerRadius)
        assertEquals(8f, rounded.cellForDrawing(1).cornerRadius)
    }

    @Test
    fun invalidCollagesAreRefused() {
        assertFailsWith<IllegalArgumentException> { collage.copy(cells = collage.cells.take(2)) }
        assertFailsWith<IllegalArgumentException> { CollageLayout("x", columns = listOf(0.6f, 0.4f), areas = listOf(CellArea(0, 0, 1, 1))) }
        assertFailsWith<IllegalArgumentException> { CollageLayout("x", areas = listOf(CellArea(0, 0, 2, 1))) }
    }

    @Test
    fun slidesMayHaveTheirOwnBackground() {
        val p = fullFixtureProject()
        assertNull(p.slides[0].background)
        val text = ProjectJson.encode(p)
        assertEquals(p, ProjectJson.load(text).project)
    }

    @Test
    fun collagePhotosAndSlideBackgroundsCountAsUsedAssets() {
        val base = minimalProject().copy(
            slides = listOf(Slide("s", background = Fill.ImageFill("bg"))),
            layers = listOf(collage.copy(cells = collage.cells.mapIndexed { i, c -> if (i == 0) c.copy(assetId = "p1", placeholder = false) else c })),
        )
        assertEquals(setOf("bg", "p1"), base.usedAssetIds())
    }
}
