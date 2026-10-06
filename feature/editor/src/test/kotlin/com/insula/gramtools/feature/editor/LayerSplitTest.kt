package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LayerSplitTest {
    private fun shape(id: String) = ShapeNode(id = id, size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), fill = Fill.Solid(com.insula.gramtools.core.model.Color.Black))
    private val project = NewProjects.format(CanvasFormat.PORTRAIT, 0).copy(
        layers = listOf(
            shape("a"), shape("b"),
            GroupNode(id = "g", size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), children = listOf(shape("g1"), shape("g2"))),
            shape("c"), shape("d"),
        ),
    )

    @Test
    fun movingSpansTheSelectedLayersAndEverythingBetween() {
        val split = LayerSplit.of(project, setOf("b", "c"))!!
        assertEquals(listOf("a"), split.below(project).layers.map { it.id })
        assertEquals(listOf("b", "g", "c"), split.moving(project).layers.map { it.id }) // g sits between: moves with them
        assertEquals(listOf("d"), split.above(project).layers.map { it.id })
        // Only the bottom layer paints the background; the others are see-through.
        assertEquals(project.background, split.below(project).background)
        assertEquals(LayerSplit.Clear, split.above(project).background)
    }

    @Test
    fun anObjectInsideAGroupMovesItsWholeGroupLayer() {
        val split = LayerSplit.of(project, setOf("g2"))!!
        assertEquals(listOf("g"), split.moving(project).layers.map { it.id })
        assertEquals(2, split.below(project).layers.size)
        assertEquals(2, split.above(project).layers.size)
    }

    @Test
    fun unknownSelectionMeansNoSplit() {
        assertNull(LayerSplit.of(project, setOf("missing")))
    }

    @Test
    fun blendModesAboveOrMovingKeepTheDesignTogether() {
        // An Overlay layer above the moving one needs what's behind it, so no split.
        val overlayAbove = project.copy(layers = project.layers.map { if (it.id == "d") (it as ShapeNode).copy(blend = com.insula.gramtools.core.model.BlendMode.OVERLAY) else it })
        assertNull(LayerSplit.of(overlayAbove, setOf("b")))
        // A blend mode below the moving layers is fine: it's drawn with what's behind it.
        val overlayBelow = project.copy(layers = project.layers.map { if (it.id == "a") (it as ShapeNode).copy(blend = com.insula.gramtools.core.model.BlendMode.OVERLAY) else it })
        assertEquals(listOf("a"), LayerSplit.of(overlayBelow, setOf("b"))!!.below(overlayBelow).layers.map { it.id })
    }
}
