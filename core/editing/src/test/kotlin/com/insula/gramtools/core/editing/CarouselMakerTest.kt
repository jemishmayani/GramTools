package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CarouselMakerTest {
    private fun photo(i: Int, w: Int = 3000, h: Int = 4000) = Asset("p$i", AssetType.IMAGE, "p$i.jpg", "p$i", w, h)

    @Test
    fun onePhotoPerSlide() {
        val p = CarouselMaker.photoDump((1..5).map { photo(it) }, CarouselAspect.PORTRAIT, 1, 0L)
        assertEquals(ProjectKind.CAROUSEL, p.kind)
        assertEquals(5, p.slides.size)
        p.layers.forEachIndexed { i, n ->
            val img = n as ImageNode
            assertEquals("p${i + 1}", img.assetId)
            assertEquals(1080f, img.size.width)
            assertEquals(1080f * i + 540f, img.transform.position.value.x)
        }
        assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
    }

    @Test
    fun collagesPerSlideWithTheRestOnTheLast() {
        val p = CarouselMaker.photoDump((1..10).map { photo(it) }, CarouselAspect.SQUARE, 4, 0L)
        assertEquals(3, p.slides.size)
        val collages = p.layers.filterIsInstance<CollageNode>()
        assertEquals(listOf(4, 4, 2), collages.map { it.cells.size })
        assertEquals((1..10).map { "p$it" }.toSet(), collages.flatMap { c -> c.cells.map { it.assetId } }.toSet())
        assertTrue(collages.all { SlideEdits.slideOf(p, it.id) == collages.indexOf(it) })
    }

    @Test
    fun aSinglePhotoStillMakesTwoSlides() {
        assertEquals(2, CarouselMaker.photoDump(listOf(photo(1)), CarouselAspect.SQUARE, 1, 0L).slides.size)
    }

    @Test
    fun panoramaSpansEverySlide() {
        val wide = photo(1, w = 9000, h = 2000)
        val slides = CarouselMaker.suggestedPanoramaSlides(wide, CarouselAspect.SQUARE)
        assertEquals(4, slides)
        val p = CarouselMaker.panorama(wide, CarouselAspect.SQUARE, slides, 0L)
        val img = p.layers.single() as ImageNode
        assertEquals(4f * 1080f, img.size.width)
        assertEquals(1080f, img.size.height)
        // Covers without stretching: a 4.5:1 photo in a 4:1 strip keeps its full height.
        assertEquals(1f, img.crop.height, 0.001f)
        assertEquals(4f / 4.5f, img.crop.width, 0.01f)
        assertEquals(listOf(img.id), SlideEdits.spanningLayers(p))
    }
}
