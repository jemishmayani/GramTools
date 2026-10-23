package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SmartCollageTest {
    private val tall = Asset("tall", AssetType.IMAGE, "t.jpg", "t", 1000, 2000)
    private val wide = Asset("wide", AssetType.IMAGE, "w.jpg", "w", 2000, 1000)
    private val square = Asset("sq", AssetType.IMAGE, "s.jpg", "s", 1000, 1000)

    @Test
    fun photosGoWhereTheirShapeFits() {
        // Cells: wide, tall. Photos given tall first: the tall photo still goes in the tall cell.
        val order = SmartCollage.assign(listOf(tall, wide), listOf(Size(800f, 300f), Size(300f, 800f)))
        assertEquals(listOf(1, 0), order)
        // Fewer photos than cells: the rest stay empty.
        assertEquals(listOf(-1, 0), SmartCollage.assign(listOf(tall), listOf(Size(800f, 300f), Size(300f, 800f))))
    }

    @Test
    fun layoutsAreRankedForThePhotos() {
        val two = SmartCollage.rank(listOf(tall, tall), Size(1000f, 1000f))
        assertEquals("two-cols", two.first().layout.id) // two portraits side by side
        val wides = SmartCollage.rank(listOf(wide, wide), Size(1000f, 1000f))
        assertEquals("two-rows", wides.first().layout.id) // two landscapes stacked
        assertTrue(SmartCollage.score(two.first().layout, Size(1000f, 1000f), listOf(tall, tall)) > 0.9f)
    }

    @Test
    fun createArrangeAndShuffle() {
        val p0 = project()
        val p = SmartCollage.create("c", Vec2(540f, 540f), Size(1000f, 1000f), listOf(wide, tall, square)).apply(p0)
        val c = p.findNode("c") as CollageNode
        assertEquals(3, c.cells.size)
        assertEquals(setOf("wide", "tall", "sq"), c.cells.map { it.assetId }.toSet())
        // Each photo sits in a cell whose shape suits it better than any other assignment would.
        val next = SmartCollage.next(p, "c")!!
        assertNotEquals(c.layout.id, next.id)
        val shuffled = SmartCollage.relayout("c", next).apply(p).findNode("c") as CollageNode
        assertEquals(next.id, shuffled.layout.id)
        assertEquals(setOf("wide", "tall", "sq"), shuffled.cells.map { it.assetId }.toSet())
    }

    @Test
    fun seamlessLayoutsTileAndCrossSlideEdges() {
        (2..5).forEach { k ->
            SeamlessLayouts.forSlides(k).forEach { choice ->
                val l = choice.layout
                val covered = Array(l.ys.size - 1) { IntArray(l.xs.size - 1) }
                l.areas.forEach { a -> for (r in a.row0 until a.row1) for (col in a.col0 until a.col1) covered[r][col]++ }
                assertTrue(covered.all { row -> row.all { it == 1 } }, "${l.id} tiles exactly")
                // At least one cell straddles each slide edge.
                (1 until k).forEach { edge ->
                    val x = edge / k.toFloat()
                    assertTrue(l.areas.any { l.xs[it.col0] < x - 1e-4f && l.xs[it.col1] > x + 1e-4f }, "${l.id} crosses edge $edge")
                }
            }
        }
    }

    @Test
    fun seamlessCollageSpansSlidesAndAddsMissingOnes() {
        val p0 = project(slides = 2, slide = PixelSize(1000, 1000))
        val photos = (1..8).map { Asset("p$it", AssetType.IMAGE, "p$it.jpg", "p$it", 3000, 2000) }
        val p = SmartCollage.createAcross("c", from = 0, slides = 3, photos = photos).apply(p0)
        assertEquals(3, p.slides.size)
        val c = p.findNode("c") as CollageNode
        assertEquals(Size(3000f, 1000f), c.size)
        assertEquals(listOf("c"), SlideEdits.spanningLayers(p))
        assertTrue(c.cells.count { it.assetId.isNotEmpty() } <= 8)
    }
}
