package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EditorStoreTest {

    // --- Test helpers ---

    private var now = 0L
    private fun store(limit: Int = EditorStore.DEFAULT_HISTORY_LIMIT) =
        EditorStore(testProject(), historyLimit = limit, clock = { now })

    private fun testProject() = Project(
        id = "p", name = "Test", createdAt = 0, updatedAt = 0,
        kind = ProjectKind.POST,
        slideSize = PixelSize(1080, 1080),
        slides = listOf(Slide("s1")),
        background = Fill.Solid(Color.White),
        layers = listOf(
            ShapeNode(
                id = "box",
                size = Size(100f, 100f),
                transform = Transform(position = Animatable(Vec2(0f, 0f))),
                fill = Fill.Solid(Color.Black),
            ),
        ),
    )

    private fun setBackground(argb: Int) = Command { p ->
        val fill = Fill.Solid(Color(argb))
        if (p.background == fill) p else p.copy(background = fill)
    }

    private fun moveBoxTo(x: Float) = Command { p ->
        p.copy(layers = p.layers.map { node ->
            if (node is ShapeNode && node.id == "box") {
                node.copy(transform = node.transform.copy(position = Animatable(Vec2(x, 0f))))
            } else node
        })
    }

    private fun Project.boxX(): Float =
        (layers.single() as ShapeNode).transform.position.value.x

    private fun Project.bg(): Int = (background as Fill.Solid).color.argb

    // --- Dispatch, undo, redo ---

    @Test
    fun dispatchAppliesAndEnablesUndo() {
        val s = store()
        assertFalse(s.canUndo.value)
        s.dispatch("Background", setBackground(1))
        assertEquals(1, s.project.value.bg())
        assertTrue(s.canUndo.value)
        assertFalse(s.canRedo.value)
        assertEquals("Background", s.undoLabel)
    }

    @Test
    fun undoAndRedoWalkHistory() {
        val s = store()
        val original = s.project.value
        s.dispatch("A", setBackground(1))
        s.dispatch("B", setBackground(2))

        s.undo()
        assertEquals(1, s.project.value.bg())
        assertTrue(s.canRedo.value)
        s.undo()
        assertSame(original, s.project.value)
        assertFalse(s.canUndo.value)
        s.undo() // nothing left: no-op

        s.redo()
        assertEquals(1, s.project.value.bg())
        s.redo()
        assertEquals(2, s.project.value.bg())
        assertFalse(s.canRedo.value)
    }

    @Test
    fun newEditClearsRedo() {
        val s = store()
        s.dispatch("A", setBackground(1))
        s.undo()
        assertTrue(s.canRedo.value)
        s.dispatch("B", setBackground(2))
        assertFalse(s.canRedo.value)
    }

    @Test
    fun unchangedResultMakesNoHistory() {
        val s = store()
        s.dispatch("Same", setBackground(Color.White.argb))
        assertFalse(s.canUndo.value)
    }

    @Test
    fun selectionIsRestoredByUndoAndRedo() {
        val s = store()
        s.setSelection(setOf("box"))
        s.dispatch("Move", moveBoxTo(10f))
        s.setSelection(emptySet())

        s.undo()
        assertEquals(setOf("box"), s.selection.value)
        s.redo()
        assertEquals(emptySet(), s.selection.value)
    }

    // --- Transactions ---

    @Test
    fun transactionCommitsOneEntry() {
        val s = store()
        s.beginTransaction("Move", "box")
        for (x in 1..50) s.update(moveBoxTo(x.toFloat()))
        assertEquals(50f, s.project.value.boxX())
        assertFalse(s.canUndo.value) // nothing recorded mid-gesture
        s.commit()

        assertTrue(s.canUndo.value)
        s.undo()
        assertEquals(0f, s.project.value.boxX())
        assertFalse(s.canUndo.value)
    }

    @Test
    fun cancelRestoresStartAndRecordsNothing() {
        val s = store()
        val start = s.project.value
        s.beginTransaction("Move", "box")
        s.update(moveBoxTo(30f))
        s.cancel()
        assertSame(start, s.project.value)
        assertFalse(s.canUndo.value)
        assertFalse(s.isInTransaction)
    }

    @Test
    fun unchangedTransactionRecordsNothing() {
        val s = store()
        s.beginTransaction("Tap", "box")
        s.commit()
        assertFalse(s.canUndo.value)
    }

    @Test
    fun undoDuringTransactionCancelsGesture() {
        val s = store()
        s.dispatch("Background", setBackground(1))
        s.beginTransaction("Move", "box")
        s.update(moveBoxTo(30f))
        s.undo()
        assertEquals(0f, s.project.value.boxX())
        assertEquals(1, s.project.value.bg()) // earlier edit untouched
        assertFalse(s.isInTransaction)
    }

    @Test
    fun overlappingEditsNeverFailAndEachStaysUndoable() {
        val s = store()
        s.commit() // nothing open: ignored
        s.cancel()
        s.update(moveBoxTo(1f)) // no gesture open: a normal edit
        assertEquals(1f, s.project.value.boxX())
        s.beginTransaction("Move")
        s.update(moveBoxTo(5f))
        s.dispatch("X", setBackground(1)) // ends the open gesture first
        assertFalse(s.isInTransaction)
        assertEquals(5f, s.project.value.boxX())
        assertEquals(1, s.project.value.bg())
        s.undo()
        assertEquals(Color.White.argb, s.project.value.bg())
        assertEquals(5f, s.project.value.boxX())
        s.undo()
        assertEquals(1f, s.project.value.boxX())
        s.beginTransaction("A")
        s.update(moveBoxTo(7f))
        s.beginTransaction("B") // a second gesture keeps the first as its own step
        s.update(moveBoxTo(9f))
        s.commit()
        s.undo()
        assertEquals(7f, s.project.value.boxX())
    }

    // --- Merging ---

    @Test
    fun rapidSameEditsOnSameTargetMerge() {
        val s = store()
        s.dispatch("Opacity", moveBoxTo(1f), "box"); now += 200
        s.dispatch("Opacity", moveBoxTo(2f), "box"); now += 200
        s.dispatch("Opacity", moveBoxTo(3f), "box") // each within 500 ms of the last
        s.undo()
        assertEquals(0f, s.project.value.boxX())
        assertFalse(s.canUndo.value)
    }

    @Test
    fun editsDoNotMergeOutsideWindowOrAcrossTargets() {
        val s = store()
        s.dispatch("Opacity", moveBoxTo(1f), "box"); now += 600
        s.dispatch("Opacity", moveBoxTo(2f), "box") // too late
        s.dispatch("Opacity", moveBoxTo(3f), "other") // different target
        s.dispatch("Opacity", moveBoxTo(4f)) // no target
        s.dispatch("Size", moveBoxTo(5f), "other") // different label
        var steps = 0
        while (s.canUndo.value) { s.undo(); steps++ }
        assertEquals(5, steps)
    }

    // --- Limit ---

    @Test
    fun historyKeepsOnlyTheLimit() {
        val s = store(limit = 100)
        for (i in 1..105) s.dispatch("Edit $i", setBackground(i))
        var steps = 0
        while (s.canUndo.value) { s.undo(); steps++ }
        assertEquals(100, steps)
        assertEquals(5, s.project.value.bg()) // the 5 oldest steps were dropped
    }

    /** The same choice tapped twice: Undo takes back the choice, not a step that did nothing. */
    @Test
    fun anEditThatChangesNothingIsNoStep() {
        val s = store()
        s.dispatch("Background", setBackground(0xFF112233.toInt()))
        s.dispatch("Background", setBackground(0xFF112233.toInt()))
        s.undo()
        assertEquals(false, s.canUndo.value)
        assertEquals(testProject(), s.project.value)
    }
}
