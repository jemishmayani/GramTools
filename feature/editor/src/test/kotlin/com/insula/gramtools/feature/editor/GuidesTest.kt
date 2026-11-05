package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.SafeZones
import com.insula.gramtools.core.editing.SnapKind
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuidesTest {
    private fun approx(e: Rect, a: Rect?) {
        requireNotNull(a)
        listOf(e.left to a.left, e.top to a.top, e.right to a.right, e.bottom to a.bottom).forEach { (x, y) ->
            assertEquals(x, y, 0.01f, "expected $e but was $a")
        }
    }

    @Test
    fun gridCropIs3x4CenteredInTheFirstSlide() {
        approx(Rect(33.75f, 0f, 1046.25f, 1350f), SafeZones.forProject(NewProjects.format(CanvasFormat.PORTRAIT, 0)).gridCrop)
        approx(Rect(135f, 0f, 945f, 1080f), SafeZones.forProject(NewProjects.format(CanvasFormat.SQUARE, 0)).gridCrop)
        approx(Rect(0f, 240f, 1080f, 1680f), SafeZones.forProject(NewProjects.format(CanvasFormat.STORY, 0)).gridCrop)
        assertNull(SafeZones.forProject(NewProjects.format(CanvasFormat.PORTRAIT_3_4, 0)).gridCrop)
        // Carousels: only the first slide is cropped.
        approx(Rect(135f, 0f, 945f, 1080f), SafeZones.forProject(NewProjects.carousel(CarouselAspect.SQUARE, 3, 0)).gridCrop)
    }

    @Test
    fun storyAndReelCoverTheInterfaceAreas() {
        val story = SafeZones.forProject(NewProjects.format(CanvasFormat.STORY, 0)).covered
        assertEquals(listOf(Rect(0f, 0f, 1080f, 250f), Rect(0f, 1670f, 1080f, 1920f)), story)
        val reel = SafeZones.forProject(NewProjects.format(CanvasFormat.REEL, 0)).covered
        assertTrue(Rect(0f, 1520f, 1080f, 1920f) in reel && Rect(960f, 0f, 1080f, 1920f) in reel)
        assertTrue(SafeZones.forProject(NewProjects.format(CanvasFormat.PORTRAIT, 0)).covered.isEmpty())
    }

    @Test
    fun gridLinesPerSlide() {
        val carousel = NewProjects.carousel(CarouselAspect.SQUARE, 2, 0)
        val (tx, ty) = gridLines(carousel, GridMode.THIRDS)
        assertEquals(listOf(360f, 720f, 1440f, 1800f), tx)
        assertEquals(listOf(360f, 720f), ty)
        val (fx, fy) = gridLines(carousel, GridMode.FINE)
        assertEquals(54f, fx.first())
        assertTrue(1080f !in fx) // slide boundaries are drawn separately
        assertEquals(38, fx.size) // 19 per slide
        assertEquals(19, fy.size)
    }

    @Test
    fun guidesBecomeSnapTargets() {
        val story = NewProjects.format(CanvasFormat.STORY, 0)
        val (_, ys) = guideSnapLines(story, GuideSettings(safeZones = true))
        assertTrue(ys.any { it.value == 250f && it.kind == SnapKind.SAFE_ZONE })
        assertTrue(ys.any { it.value == 1670f })
        assertTrue(guideSnapLines(story, GuideSettings()).first.isEmpty())
    }

    @Test
    fun rulerStepsAreReadable() {
        assertEquals(100f, rulerStep(zoom = 1f, minScreenPx = 60f))
        assertEquals(500f, rulerStep(zoom = 0.2f, minScreenPx = 60f))
        assertEquals(10f, rulerStep(zoom = 8f, minScreenPx = 60f))
    }
}
