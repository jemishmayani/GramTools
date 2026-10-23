package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.hitTest
import com.insula.gramtools.core.editing.geometry.removeNodes
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.CellArea
import com.insula.gramtools.core.model.CollageLayout
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollageTreeTest {
    private fun at(x: Float, y: Float) = Transform(position = Animatable(Vec2(x, y)))
    private val layout = CollageLayout("side-by-side", columns = listOf(0.5f), areas = listOf(CellArea(0, 0, 1, 1), CellArea(1, 0, 2, 1)))
    private val collage = CollageNode(
        id = "c", size = Size(800f, 400f), transform = at(500f, 500f), layout = layout, gap = 0f,
        cells = listOf(
            ImageNode(id = "a", size = Size(1f, 1f), transform = at(0f, 0f), assetId = "pa", crop = ImageCrop(0f, 0.25f, 1f, 0.75f)),
            ImageNode(id = "b", size = Size(1f, 1f), transform = at(0f, 0f), assetId = "pb"),
        ),
    ).withCellFrames()
    private val p = project(listOf(collage))

    @Test
    fun cellsAreFoundAndPlacedLikeChildren() {
        assertEquals(collage, p.collageOf("a"))
        assertEquals(Size(400f, 400f), p.findNode("b")!!.size)
        assertEquals(listOf("c", "a", "b"), p.allNodes().map { it.id })
        // Cell b covers the right half of the collage on the artboard.
        val r = p.artboardBounds("b")!!
        assertEquals(500f, r.left, 0.01f); assertEquals(900f, r.right, 0.01f); assertEquals(300f, r.top, 0.01f)
        // Tapping the right half finds the collage, then cell b.
        assertEquals(listOf("c", "b"), p.hitTest(Vec2(700f, 500f))!!.map { it.id })
    }

    @Test
    fun editingACellKeepsItsFrame() {
        val q = p.updateNode("a") { (it as ImageNode).copy(flipX = true, size = Size(5f, 5f)) }
        val a = q.findNode("a") as ImageNode
        assertTrue(a.flipX)
        assertEquals(Size(400f, 400f), a.size) // the layout decides
        // Removing a cell's photo empties the cell instead of removing it.
        val emptied = q.removeNodes(setOf("b")).findNode("c") as CollageNode
        assertEquals(2, emptied.cells.size)
        assertTrue(emptied.cells[1].placeholder && emptied.cells[1].assetId.isEmpty())
    }

    @Test
    fun resizingReflowsCellsAndKeepsPhotosUndistorted() {
        // Twice as tall: each cell goes from square to 1:2; the crop narrows to match, keeping its center.
        val tall = CollageEdits.resized(collage, Size(800f, 800f))
        assertEquals(Size(400f, 800f), tall.laidOutCells()[0].size)
        val before = collage.cells[0].crop
        val after = tall.cells[0].crop
        val photoAspect = (before.width / before.height) // photo w:h per crop unit, for a square frame
        assertEquals(0.5f, (after.width / after.height) / photoAspect, 0.01f)
        assertEquals((before.left + before.right) / 2f, (after.left + after.right) / 2f, 0.01f)
        assertEquals((before.top + before.bottom) / 2f, (after.top + after.bottom) / 2f, 0.01f)
    }

    @Test
    fun refitStaysInsideThePhoto() {
        val c = CollageEdits.refitCrop(ImageCrop(0f, 0f, 1f, 1f), Size(100f, 100f), Size(400f, 100f))
        assertTrue(c.left >= 0f && c.top >= 0f && c.right <= 1f && c.bottom <= 1f)
        assertEquals(4f, c.width / c.height, 0.01f)
    }

    @Test
    fun brandRecolorsACollageBackground() {
        val tagged = p.updateNode("c") { (it as CollageNode).copy(background = Fill.Solid(Color.White, role = com.insula.gramtools.core.model.ColorRole.BACKGROUND)) }
        val brand = Brand(mapOf(com.insula.gramtools.core.model.ColorRole.BACKGROUND to Color.Black), com.insula.gramtools.core.model.FontRef(family = "inter"), com.insula.gramtools.core.model.FontRef(family = "inter"))
        val q = BrandEdits.apply(brand).apply(tagged)
        assertEquals(Color.Black, ((q.findNode("c") as CollageNode).background as Fill.Solid).color)
    }
}
