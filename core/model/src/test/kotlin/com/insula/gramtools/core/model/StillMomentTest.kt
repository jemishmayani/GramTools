package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** A design as a still picture of one moment: only what's on screen then. */
class StillMomentTest {
    private fun layer(id: String, startMs: Long = 0, endMs: Long? = null) = ShapeNode(
        id = id, size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), fill = Fill.Solid(Color.Black),
        animation = LayerAnimation(startMs = startMs, endMs = endMs, enter = Motion("fade")),
    )

    private fun design(vararg layers: Node, length: Long = 6_000) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST, slideSize = PixelSize(100, 100),
        slides = listOf(Slide("s")), background = Fill.Solid(Color.White), layers = layers.toList(), timeline = Timeline(durationMs = length),
    )

    private fun Project.ids() = layers.map { it.id }

    @Test
    fun onlyWhatIsOnScreenThenIsLeft() {
        val reel = design(layer("a", 0, 2_000), layer("b", 2_000, 4_000), layer("c", 4_000))
        assertEquals(listOf("a"), reel.stillAt(0).ids())
        assertEquals(listOf("b"), reel.stillAt(2_000).ids(), "the next one is there as it comes in")
        assertEquals(listOf("c"), reel.stillAt(6_000).ids(), "the end shows what the design ends on")
    }

    @Test
    fun groupsKeepWhatShowsInThem() {
        val group = GroupNode(id = "g", size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), children = listOf(layer("x", 0, 1_000), layer("y", 3_000)))
        val still = design(group, layer("z")).stillAt(500)
        assertEquals(listOf("x"), (still.layers.first() as GroupNode).children.map { it.id })
    }

    @Test
    fun aMomentWithNothingInItShowsEverything() {
        val late = design(layer("a", 1_000, 2_000), layer("b", 2_000))
        assertSame(late, late.stillAt(0))
    }

    @Test
    fun aStillDesignIsLeftAlone() {
        val still = design(layer("a", 0, 2_000), layer("b", 2_000), length = 0)
        assertSame(still, still.stillAt(0))
    }
}
