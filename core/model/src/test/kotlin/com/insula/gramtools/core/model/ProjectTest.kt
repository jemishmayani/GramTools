package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class ProjectTest {

    @Test
    fun artboardSpansAllSlides() {
        val p = fullFixtureProject()
        assertEquals(3240, p.artboardWidth)
        assertEquals(1350, p.artboardHeight)
        assertEquals(Rect(1080f, 0f, 2160f, 1350f), p.slideRect(1))
    }

    @Test
    fun singleSlideArtboardEqualsSlide() {
        val p = minimalProject()
        assertEquals(p.slideRect(0), p.artboardRect())
    }

    @Test
    fun invalidProjectsAreRejected() {
        assertFailsWith<IllegalArgumentException> { minimalProject().copy(slides = emptyList()) }
        assertFailsWith<IllegalArgumentException> { minimalProject().copy(slides = listOf(Slide("a"), Slide("a"))) }
        assertFailsWith<IllegalArgumentException> { PixelSize(0, 1080) }
        assertFailsWith<IllegalArgumentException> { minimalProject().slideRect(1) }
    }

    @Test
    fun colorHexRoundTrips() {
        val c = Color.fromHex("#80123ABC")
        assertEquals("#80123ABC", c.toHex())
        assertEquals(c, Color.fromHex(c.toHex()))
        assertFailsWith<IllegalArgumentException> { Color.fromHex("#123") }
    }

    @Test
    fun newIdsAreUnique() {
        assertNotEquals(newId(), newId())
    }
}
