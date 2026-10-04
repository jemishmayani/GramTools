package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EditsTest {

    private fun Project.ids() = layers.map { it.id }
    private fun Project.corners(id: String): List<Vec2> {
        val m = localToArtboard(id)!!
        val n = findNode(id)!!
        return listOf(Vec2(0f, 0f), Vec2(n.size.width, 0f), Vec2(n.size.width, n.size.height), Vec2(0f, n.size.height)).map(m::map)
    }
    private fun assertSameCorners(before: Project, after: Project, id: String) =
        before.corners(id).zip(after.corners(id)).forEach { (a, b) -> assertClose(a, b, 0.05f, id) }

    // --- Create and delete ---

    @Test
    fun addAndDelete() {
        val shape = Edits.newShape(ShapeType.ELLIPSE, Vec2(540f, 540f), 300f, Fill.Solid(Color.Black), id = "n")
        val added = Edits.add(shape).apply(project(listOf(rect("a", 0f, 0f, 10f, 10f))))
        assertEquals(listOf("a", "n"), added.ids())
        assertEquals("Ellipse", added.findNode("n")!!.name)
        assertEquals(listOf("n", "a"), Edits.add(shape, index = 0).apply(project(listOf(rect("a", 0f, 0f, 10f, 10f)))).ids())
        assertEquals(listOf("a"), Edits.delete(listOf("n")).apply(added).ids())
        assertSame(added, Edits.delete(listOf("missing")).apply(added))
    }

    @Test
    fun addIntoGroup() {
        val p = Edits.add(rect("n", 1f, 1f, 1f, 1f), parentId = "g").apply(project(listOf(group("g", 0f, 0f, 10f, 10f, emptyList()))))
        assertEquals(listOf("n"), (p.layers.single() as GroupNode).children.map { it.id })
    }

    @Test
    fun duplicatePlacesOffsetCopyAboveOriginal() {
        val p = project(listOf(rect("a", 100f, 100f, 10f, 10f), rect("b", 0f, 0f, 10f, 10f)))
        val d = Edits.duplicate(listOf("a"), listOf("a2")).apply(p)
        assertEquals(listOf("a", "a2", "b"), d.ids())
        assertClose(Vec2(140f, 140f), d.findNode("a2")!!.transform.position.value)
    }

    @Test
    fun duplicatedGroupGetsFreshChildIds() {
        val p = project(listOf(group("g", 100f, 100f, 50f, 50f, listOf(rect("c", 10f, 10f, 5f, 5f)))))
        val copy = Edits.duplicate(listOf("g"), listOf("g2")).apply(p).findNode("g2") as GroupNode
        assertNotEquals("c", copy.children.single().id)
    }

    // --- Frame and appearance ---

    @Test
    fun setFrameUsesTopLeftAndScaledSize() {
        val p = project(listOf(rect("a", 100f, 100f, 100f, 100f)))
        val moved = Edits.setFrame("a", x = 0f, y = 0f).apply(p)
        assertClose(Vec2(50f, 50f), moved.findNode("a")!!.transform.position.value)
        val wider = Edits.setFrame("a", width = 200f, rotation = 370f).apply(moved)
        assertClose(200f, wider.findNode("a")!!.size.width)
        assertClose(Rect(0f, 0f, 200f, 100f), Edits.setFrame("a", rotation = 0f).apply(wider).artboardBounds("a"))
        assertClose(10f, wider.findNode("a")!!.transform.rotation.value)
    }

    @Test
    fun appearanceAndLayerState() {
        val p = project(listOf(rect("a", 0f, 0f, 10f, 10f)))
        val red = Fill.Solid(Color.fromHex("#FFFF0000"))
        var q = Edits.setFill(listOf("a"), red).apply(p)
        q = Edits.setCornerRadius(listOf("a"), -5f).apply(q)
        q = Edits.setOpacity(listOf("a"), 3f).apply(q)
        q = Edits.setLocked(listOf("a"), true).apply(q)
        q = Edits.setHidden(listOf("a"), true).apply(q)
        q = Edits.rename("a", "  Logo  ").apply(q)
        val a = q.findNode("a") as ShapeNode
        assertEquals(red, a.fill)
        assertEquals(0f, a.cornerRadius)
        assertEquals(1f, a.opacity.value)
        assertTrue(a.locked && a.hidden)
        assertEquals("Logo", a.name)
        assertSame(q, Edits.rename("a", "   ").apply(q))
        assertEquals(red, Edits.setBackground(red).apply(p).background)
    }

    // --- Order ---

    @Test
    fun arrangeMovesWithinSiblings() {
        val p = project(listOf("a", "b", "c", "d").map { rect(it, 0f, 0f, 1f, 1f) })
        assertEquals(listOf("a", "c", "b", "d"), Edits.arrange(listOf("b"), Arrange.FORWARD).apply(p).ids())
        assertEquals(listOf("a", "c", "b", "d"), Edits.arrange(listOf("c"), Arrange.BACKWARD).apply(p).ids())
        assertEquals(listOf("a", "d", "b", "c"), Edits.arrange(listOf("b", "c"), Arrange.TO_FRONT).apply(p).ids())
        assertEquals(listOf("b", "d", "a", "c"), Edits.arrange(listOf("b", "d"), Arrange.TO_BACK).apply(p).ids())
        assertSame(p, Edits.arrange(listOf("d"), Arrange.FORWARD).apply(p))
        assertEquals(listOf("b", "c", "a", "d"), Edits.moveToIndex("a", 2).apply(p).ids())
    }

    // --- Group and ungroup ---

    @Test
    fun groupKeepsEveryObjectInPlace() {
        val p = project(listOf(
            rect("a", 100f, 100f, 50f, 50f, rotation = 30f),
            rect("x", 900f, 900f, 10f, 10f),
            rect("b", 300f, 200f, 80f, 40f),
        ))
        val g = Edits.group(listOf("a", "b"), "g").apply(p)
        assertEquals(listOf("x", "g"), g.ids()) // group takes the front-most member's place
        assertEquals(listOf("a", "b"), (g.findNode("g") as GroupNode).children.map { it.id })
        assertSameCorners(p, g, "a")
        assertSameCorners(p, g, "b")
    }

    @Test
    fun ungroupRestoresPositionsThroughRotationAndScale() {
        val p = project(listOf(rect("a", 100f, 100f, 50f, 50f, rotation = 20f), rect("b", 300f, 200f, 80f, 40f)))
        val grouped = Edits.group(listOf("a", "b"), "g").apply(p)
        // Rotate and uniformly scale the group, then ungroup: children must stay where they appear.
        val transformed = Edits.replace(grouped.findNode("g")!!.let { g ->
            (g as GroupNode).copy(transform = g.transform.copy(
                rotation = g.transform.rotation.copy(value = 35f),
                scale = g.transform.scale.copy(value = Vec2(2f, 2f)),
            ))
        }).apply(grouped)
        val ungrouped = Edits.ungroup("g").apply(transformed)
        assertEquals(listOf("a", "b"), ungrouped.ids())
        assertSameCorners(transformed, ungrouped, "a")
        assertSameCorners(transformed, ungrouped, "b")
    }

    @Test
    fun ungroupHandlesNonUniformScaleWithRightAngles() {
        val g = group("g", 500f, 500f, 200f, 200f, listOf(rect("c", 50f, 100f, 40f, 20f, rotation = 90f)), scale = Vec2(2f, 3f))
        val p = project(listOf(g))
        assertSameCorners(p, Edits.ungroup("g").apply(p), "c")
    }

    @Test
    fun groupThenUngroupRoundTrips() {
        val p = project(listOf(rect("a", 100f, 100f, 50f, 50f), rect("b", 300f, 200f, 80f, 40f)))
        val back = Edits.ungroup("g").apply(Edits.group(listOf("a", "b"), "g").apply(p))
        p.layers.zip(back.layers).forEach { (x, y) -> assertClose(x.transform.position.value, y.transform.position.value) }
        assertEquals(p.ids(), back.ids())
    }

    @Test
    fun groupNeedsTwoSiblings() {
        val p = project(listOf(rect("a", 0f, 0f, 1f, 1f), group("g", 0f, 0f, 10f, 10f, listOf(rect("c", 0f, 0f, 1f, 1f)))))
        assertSame(p, Edits.group(listOf("a"), "n").apply(p))
        assertSame(p, Edits.group(listOf("a", "c"), "n").apply(p)) // different parents
        assertNull(Edits.ungroup("a").apply(p).findNode("n"))
    }

    // --- Align and distribute ---

    @Test
    fun singleObjectAlignsToItsSlide() {
        val p = project(listOf(rect("a", 150f, 50f, 20f, 20f)), slides = 3, slide = com.insula.gramtools.core.model.PixelSize(100, 100))
        assertClose(Rect(100f, 40f, 120f, 60f), Edits.align(listOf("a"), Alignment.LEFT).apply(p).artboardBounds("a"))
        assertClose(Rect(180f, 40f, 200f, 60f), Edits.align(listOf("a"), Alignment.RIGHT).apply(p).artboardBounds("a"))
        assertClose(Rect(140f, 80f, 160f, 100f), Edits.align(listOf("a"), Alignment.BOTTOM).apply(p).artboardBounds("a"))
    }

    @Test
    fun severalObjectsAlignToCombinedBounds() {
        val p = project(listOf(rect("a", 100f, 100f, 20f, 20f), rect("b", 300f, 400f, 40f, 40f)))
        val left = Edits.align(listOf("a", "b"), Alignment.LEFT).apply(p)
        assertClose(90f, left.artboardBounds("b")!!.left)
        val middle = Edits.align(listOf("a", "b"), Alignment.CENTER_V).apply(p)
        assertClose(255f, middle.artboardBounds("a")!!.centerYOf())
        assertClose(255f, middle.artboardBounds("b")!!.centerYOf())
    }

    private fun Rect.centerYOf() = (top + bottom) / 2f

    @Test
    fun distributeMakesEqualGaps() {
        val p = project(listOf(rect("a", 10f, 0f, 20f, 10f), rect("b", 40f, 0f, 20f, 10f), rect("c", 190f, 0f, 20f, 10f)))
        val d = Edits.distribute(listOf("c", "a", "b"), Axis.HORIZONTAL).apply(p)
        val a = d.artboardBounds("a")!!; val b = d.artboardBounds("b")!!; val c = d.artboardBounds("c")!!
        assertClose(0f, a.left); assertClose(200f, c.right) // outer two stay
        assertClose(b.left - a.right, c.left - b.right)
        assertSame(p, Edits.distribute(listOf("a", "b"), Axis.HORIZONTAL).apply(p))
    }

    // --- Integration ---

    @Test
    fun everyEditIsOneUndoStepAndFileFormatIsUnchanged() {
        val store = EditorStore(project())
        val start = store.project.value
        store.dispatch("Add", Edits.add(rect("a", 10f, 10f, 10f, 10f)))
        store.dispatch("Duplicate", Edits.duplicate(listOf("a"), listOf("b")))
        store.dispatch("Group", Edits.group(listOf("a", "b"), "g"))
        store.dispatch("Align", Edits.align(listOf("g"), Alignment.CENTER_H))
        val end = store.project.value
        assertEquals(end, ProjectJson.decode(ProjectJson.encode(end))) // still plain v1 data
        repeat(4) { store.undo() }
        assertSame(start, store.project.value)
        repeat(4) { store.redo() }
        assertEquals(end, store.project.value)
    }

    @Suppress("unused")
    private fun Node.isShape() = this is ShapeNode
}
