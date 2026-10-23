package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CellMoveTest {
    private fun photo(id: String, w: Int = 4000, h: Int = 3000) = Asset(id, AssetType.IMAGE, "$id.jpg", id, w, h)
    private val grid = CollageLayouts.byId("grid-2x2")!!.layout

    private fun two() = CollageEdits.create("c", Vec2(540f, 540f), Size(1000f, 1000f), grid, listOf(photo("a"), photo("b")), gap = 20f).apply(project(slides = 2))
        .let { CollageEdits.create("d", Vec2(1620f, 540f), Size(1000f, 500f), grid, listOf(photo("x")), gap = 20f).apply(it) }

    private fun cells(p: com.insula.gramtools.core.model.Project, id: String) = (p.findNode(id) as CollageNode).cells

    @Test
    fun aPhotoMovesIntoAnEmptyCellOfTheSameCollage() {
        val p = two()
        val from = cells(p, "c")[0].id
        val empty = cells(p, "c")[3].id
        val q = CollageEdits.exchange(from, empty).apply(p)
        assertEquals("", cells(q, "c")[0].assetId, "the first cell is a photo spot now")
        assertEquals("a", cells(q, "c")[3].assetId)
        assertEquals(from, cells(q, "c")[3].id, "the photo travels with its cell (and stays selected)")
    }

    @Test
    fun photosTradePlacesAcrossCollagesAndCoverTheirNewCells() {
        val p = two()
        val a = cells(p, "c")[0].id
        val x = cells(p, "d")[0].id
        val q = CollageEdits.exchange(a, x).apply(p)
        assertEquals("x", cells(q, "c")[0].assetId)
        assertEquals("a", cells(q, "d")[0].assetId)
        // Each covers its new cell's shape: the crop's aspect matches the cell's.
        val d = q.findNode("d") as CollageNode
        val f = d.cellFrame(0)
        val crop = d.cells[0].crop
        val cropAspect = (crop.right - crop.left) * 4000f / ((crop.bottom - crop.top) * 3000f)
        assertTrue(kotlin.math.abs(cropAspect - f.width / f.height) < 0.02f, "crop $cropAspect vs cell ${f.width / f.height}")
        assertSame(p, CollageEdits.exchange(a, a).apply(p), "onto itself: nothing changes")
    }
}
