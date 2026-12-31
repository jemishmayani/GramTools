package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Slide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlideEditsTest {
    // Three 1000-wide slides: a on slide 0, b on slide 1, c on slide 2, and a ribbon across slides 0-1.
    private val p = project(
        listOf(
            rect("a", 500f, 500f, 200f, 200f),
            rect("b", 1500f, 500f, 200f, 200f),
            rect("c", 2500f, 500f, 200f, 200f),
            rect("ribbon", 1000f, 900f, 1400f, 50f),
        ),
        slides = 3, slide = com.insula.gramtools.core.model.PixelSize(1000, 1000),
    )

    private fun x(q: com.insula.gramtools.core.model.Project, id: String) = q.findNode(id)!!.transform.position.value.x

    @Test
    fun layersBelongToTheSlideHoldingTheirCenter() {
        assertEquals(0, SlideEdits.slideOf(p, "a"))
        assertEquals(2, SlideEdits.slideOf(p, "c"))
        assertEquals(listOf("ribbon"), SlideEdits.spanningLayers(p))
    }

    @Test
    fun insertingASlideMovesLaterLayers() {
        val q = SlideEdits.insert(1, Slide("new")).apply(p)
        assertEquals(listOf("s0", "new", "s1", "s2"), q.slides.map { it.id })
        assertEquals(500f, x(q, "a"))
        assertEquals(2500f, x(q, "b"))
        assertEquals(3500f, x(q, "c"))
        assertEquals(1000f, x(q, "ribbon")) // spans slides: stays put
    }

    @Test
    fun deletingASlideRemovesItsLayersAndClosesTheGap() {
        val q = SlideEdits.delete(1).apply(p)
        assertEquals(listOf("s0", "s2"), q.slides.map { it.id })
        assertNull(q.findNode("b"))
        assertEquals(1500f, x(q, "c"))
        assertEquals(1000f, x(q, "ribbon"))
        // The last slide can't be deleted.
        val one = project(listOf(rect("z", 10f, 10f, 5f, 5f)))
        assertEquals(one, SlideEdits.delete(0).apply(one))
    }

    @Test
    fun movingASlideTakesItsLayers() {
        val q = SlideEdits.move(0, 2).apply(p)
        assertEquals(listOf("s1", "s2", "s0"), q.slides.map { it.id })
        assertEquals(2500f, x(q, "a"))
        assertEquals(500f, x(q, "b"))
        assertEquals(1500f, x(q, "c"))
        assertEquals(p, SlideEdits.move(2, 0).apply(SlideEdits.move(0, 2).apply(p)).let { back ->
            // Moving back restores everything (ribbon never moved).
            back
        })
    }

    @Test
    fun duplicatingASlideCopiesItsLayersAndBackground() {
        val withBg = SlideEdits.setSlideBackground(1, Fill.Solid(Color.Black)).apply(p)
        val q = SlideEdits.duplicate(1, newSlideId = "copy").apply(withBg)
        assertEquals(listOf("s0", "s1", "copy", "s2"), q.slides.map { it.id })
        assertEquals(Fill.Solid(Color.Black), q.slides[2].background)
        val copies = q.layers.filter { it.id !in setOf("a", "b", "c", "ribbon") }
        assertEquals(1, copies.size)
        assertEquals(2500f, copies.single().transform.position.value.x)
        assertEquals(3500f, x(q, "c"))
        // The copy sits right above the original.
        assertEquals(q.layers.indexOfFirst { it.id == "b" } + 1, q.layers.indexOf(copies.single()))
    }

    @Test
    fun slideLimitAndPostsBecomingCarousels() {
        val post = project(listOf(rect("a", 500f, 500f, 100f, 100f)))
        assertEquals(ProjectKind.POST, post.kind)
        assertEquals(ProjectKind.CAROUSEL, SlideEdits.insert(1).apply(post).kind)
        val full = project(slides = SlideEdits.MAX_SLIDES)
        assertEquals(full, SlideEdits.insert(0).apply(full))
        assertEquals(full, SlideEdits.duplicate(0).apply(full))
    }

    @Test
    fun copyPasteAndMoveBetweenSlides() {
        val pasted = SlideEdits.paste(listOf(p.findNode("a")!!), fromSlide = 0, target = 2, newIds = listOf("a2")).apply(p)
        assertEquals(2500f, x(pasted, "a2"))
        assertEquals(p.findNode("a")!!.transform.position.value.y, pasted.findNode("a2")!!.transform.position.value.y)
        assertEquals("a2", pasted.layers.last().id) // on top
        val moved = SlideEdits.moveToSlide(listOf("c"), 0).apply(p)
        assertEquals(500f, x(moved, "c"))
    }

    @Test
    fun backgroundsPerSlideOrForAll() {
        val one = SlideEdits.setSlideBackground(2, Fill.Solid(Color.Black)).apply(p)
        assertEquals(Fill.Solid(Color.Black), one.slides[2].background)
        assertNull(one.slides[0].background)
        val all = SlideEdits.setAllBackgrounds(Fill.Solid(Color.fromHex("#FF00FF00"))).apply(one)
        assertTrue(all.slides.all { it.background == null })
        assertNotEquals(p.background, all.background)
    }

    @Test
    fun aSlideFromAnotherDesignArrivesInPlaceAndFitted() {
        // Slide 1 of p (1000 x 1000) into a 500 x 1000 design: scaled by 0.5 inside one group, centered.
        val layers = SlideEdits.layersOfSlide(p, 1, com.insula.gramtools.core.model.PixelSize(500, 1000))
        val group = layers.single() as com.insula.gramtools.core.model.GroupNode
        assertEquals(listOf("b"), group.children.map { it.id })
        assertEquals(500f, group.children.single().transform.position.value.x) // moved to the left edge
        assertEquals(0.5f, group.transform.scale.value.x)
        // Same size: the layers themselves, moved to the left edge.
        val same = SlideEdits.layersOfSlide(p, 2, p.slideSize)
        assertEquals(500f, same.single().transform.position.value.x)
        val q = SlideEdits.insertWith(3, Slide("t"), same).apply(p)
        assertEquals(4, q.slides.size)
        val added = q.layers.last()
        assertNotEquals("c", added.id)
        assertEquals(3500f, added.transform.position.value.x)
    }

    @Test
    fun aTemplatesSlideBringsEveryFileItNeeds() {
        fun photo(id: String) = com.insula.gramtools.core.model.Asset(id, com.insula.gramtools.core.model.AssetType.IMAGE, "$id.jpg", id, 10, 10)
        val cut = com.insula.gramtools.core.model.ImageNode(id = "i", size = com.insula.gramtools.core.model.Size(10f, 10f), assetId = "cut", transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(5f, 5f))), cutFrom = "whole")
        val design = project(listOf(cut)).copy(assets = listOf("cut", "whole", "behind", "other").associateWith(::photo))
        val slide = com.insula.gramtools.core.model.Slide("new", background = com.insula.gramtools.core.model.Fill.ImageFill("behind"))
        assertEquals(setOf("cut", "whole", "behind"), SlideEdits.assetsOf(design, slide, design.layers).keys)
    }
}
