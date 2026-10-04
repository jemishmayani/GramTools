package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FormatsTest {
    @Test
    fun presetsMatchInstagramSizes() {
        assertEquals(PixelSize(1080, 1080), CanvasFormat.SQUARE.size)
        assertEquals(PixelSize(1080, 1350), CanvasFormat.PORTRAIT.size)
        assertEquals(PixelSize(1080, 1440), CanvasFormat.PORTRAIT_3_4.size)
        assertEquals(PixelSize(1080, 566), CanvasFormat.LANDSCAPE.size)
        assertEquals(PixelSize(1080, 1920), CanvasFormat.STORY.size)
        assertEquals(ProjectKind.REEL, CanvasFormat.REEL.kind)
    }

    @Test
    fun newProjectsAreValidAndRoundTrip() {
        val post = NewProjects.format(CanvasFormat.PORTRAIT, nowMs = 5)
        assertEquals(1, post.slides.size)
        assertEquals("Post 4:5", post.name)
        assertEquals(5, post.createdAt)

        val carousel = NewProjects.carousel(CarouselAspect.SQUARE, slideCount = 5, nowMs = 5)
        assertEquals(5, carousel.slides.size)
        assertEquals(5400, carousel.artboardWidth)
        assertEquals(carousel, ProjectJson.decode(ProjectJson.encode(carousel)))
    }

    @Test
    fun limitsAreEnforced() {
        assertFailsWith<IllegalArgumentException> { NewProjects.carousel(CarouselAspect.SQUARE, 1, 0) }
        assertFailsWith<IllegalArgumentException> { NewProjects.carousel(CarouselAspect.SQUARE, 21, 0) }
        assertFailsWith<IllegalArgumentException> { NewProjects.custom(319, 1000, 0) }
        assertFailsWith<IllegalArgumentException> { NewProjects.custom(1000, 4097, 0) }
        assertEquals(PixelSize(320, 4096), NewProjects.custom(320, 4096, 0).slideSize)
    }
}
