package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollageEditsTest {
    private fun photo(id: String, w: Int = 4000, h: Int = 3000) = Asset(id, AssetType.IMAGE, "$id.jpg", id, w, h)
    private val grid = CollageLayouts.byId("grid-2x2")!!.layout

    private fun made(photos: List<Asset> = listOf(photo("a"), photo("b"))) =
        CollageEdits.create("c", Vec2(540f, 540f), Size(1000f, 1000f), grid, photos, gap = 20f).apply(project())

    private fun collage(p: com.insula.gramtools.core.model.Project) = p.findNode("c") as CollageNode

    @Test
    fun everyLayoutTilesItsAreaExactly() {
        assertTrue(CollageLayouts.all.size >= 28)
        assertEquals(CollageLayouts.all.size, CollageLayouts.all.map { it.layout.id }.toSet().size)
        (2..9).forEach { n -> assertTrue(CollageLayouts.forPhotos(n).isNotEmpty(), "layouts for $n photos") }
        CollageLayouts.all.forEach { choice ->
            val l = choice.layout
            val covered = Array(l.ys.size - 1) { IntArray(l.xs.size - 1) }
            l.areas.forEach { a -> for (r in a.row0 until a.row1) for (col in a.col0 until a.col1) covered[r][col]++ }
            assertTrue(covered.all { row -> row.all { it == 1 } }, "${l.id}: every grid cell covered exactly once")
        }
    }

    @Test
    fun createFillsTheFirstCellsAndCoversThem() {
        val c = collage(made())
        assertEquals(4, c.cells.size)
        assertEquals(listOf("a", "b", "", ""), c.cells.map { it.assetId })
        assertTrue(c.cells[2].placeholder)
        // A 4:3 photo in a square cell is cropped to its middle 3/4 across.
        assertEquals(0.75f, c.cells[0].crop.width, 0.01f)
    }

    @Test
    fun fillPutsPhotosIntoEmptyCellsFirst() {
        val p = made()
        val q = CollageEdits.fill("c", listOf(photo("x"), photo("y"), photo("z"))).apply(p)
        assertEquals(listOf("z", "b", "x", "y"), collage(q).cells.map { it.assetId })
        assertTrue(q.assets.keys.containsAll(listOf("x", "y", "z")))
    }

    @Test
    fun changingLayoutKeepsPhotosInOrder() {
        val p = made()
        val three = CollageLayouts.byId("three-cols")!!.layout
        val q = CollageEdits.setLayout("c", three).apply(p)
        assertEquals(listOf("a", "b", ""), collage(q).cells.map { it.assetId })
        // Tall thin cells now: the 4:3 photo is cropped much narrower.
        assertTrue(collage(q).cells[0].crop.width < 0.5f)
        val nine = CollageEdits.setLayout("c", CollageLayouts.byId("grid-3x3")!!.layout).apply(p)
        assertEquals(9, collage(nine).cells.size)
    }

    @Test
    fun dividersMoveWithinLimitsAndCellsReflow() {
        val p = made()
        val q = CollageEdits.moveDivider("c", vertical = true, line = 0, fraction = 0.7f).apply(p)
        assertEquals(0.7f, collage(q).layout.columns[0], 0.001f)
        assertTrue(collage(q).laidOutCells()[0].size.width > collage(q).laidOutCells()[1].size.width)
        val far = CollageEdits.moveDivider("c", vertical = true, line = 0, fraction = 0.999f).apply(p)
        assertEquals(1f - CollageEdits.MIN_CELL_FRACTION, collage(far).layout.columns[0], 0.001f)
        assertEquals(p, CollageEdits.moveDivider("c", vertical = true, line = 5, fraction = 0.5f).apply(p))
    }

    @Test
    fun swappingMovesPhotosWithTheirLooks() {
        val p = made().let { pr -> CollageEdits.setSpacing("c", gap = 40f, margin = 30f, corner = 12f).apply(pr) }
        val c = collage(p)
        assertEquals(40f, c.gap); assertEquals(30f, c.margin); assertEquals(12f, c.cornerRadius)
        val flipped = ImageEdits.update(listOf(c.cells[0].id)) { it.copy(flipX = true) }.apply(p)
        val q = CollageEdits.swap("c", 0, 3).apply(flipped)
        val cells = collage(q).cells
        assertEquals("", cells[0].assetId)
        assertEquals("a", cells[3].assetId)
        assertTrue(cells[3].flipX)
    }

    @Test
    fun ungroupLeavesPhotosWhereTheyWere() {
        val p = made()
        val before = p.artboardBounds(collage(p).cells[1].id)!!
        val q = CollageEdits.ungroup("c").apply(p)
        assertNull(q.findNode("c"))
        val photos = q.layers.filterIsInstance<ImageNode>()
        assertEquals(4, photos.size)
        val after = q.artboardBounds(photos[1].id)!!
        assertEquals(before.left, after.left, 0.01f); assertEquals(before.top, after.top, 0.01f)
        assertEquals(before.width, after.width, 0.01f)
    }
}
