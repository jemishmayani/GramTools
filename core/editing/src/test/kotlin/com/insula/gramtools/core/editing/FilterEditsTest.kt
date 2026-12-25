package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.PhotoFilter
import com.insula.gramtools.core.model.Project
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilterEditsTest {
    private fun photo(id: String) = Asset(id = id, type = AssetType.IMAGE, fileName = "$id.jpg", sha256 = id, width = 1200, height = 1600)
    private val warm = PhotoFilter("warm")
    private val mono = PhotoFilter("mono", 0.6f)
    private fun Project.photos() = allNodes().filterIsInstance<ImageNode>()

    @Test
    fun pickedFiltersGoIntoTheReel() {
        val made = FilterEdits.byFile(CarouselMaker.photosToReel(listOf("a", "b", "c").map(::photo), null, 0L), mapOf("a" to warm, "c" to mono))
        assertEquals(listOf(warm, null, mono), made.photos().map { it.filter })
        assertEquals(setOf("Filters"), ToolsInUse.of(made, setOf(made.photos()[0].id)).filter { it == "Filters" }.toSet())
        assertTrue("Filters" !in ToolsInUse.of(made, setOf(made.photos()[1].id)))
    }

    @Test
    fun collagePhotosKeepTheirsToo() {
        val made = FilterEdits.byFile(CarouselMaker.photoDump(listOf("a", "b", "c", "d").map(::photo), com.insula.gramtools.core.model.CarouselAspect.PORTRAIT, 2, 0L), mapOf("b" to warm))
        assertEquals(mapOf("a" to null, "b" to warm, "c" to null, "d" to null), made.photos().associate { it.assetId to it.filter })
    }

    @Test
    fun oneFilterOnEveryPhoto() {
        val p = CarouselMaker.photosToReel(listOf("a", "b", "c").map(::photo), null, 0L)
        val first = p.photos()[0].id
        val one = FilterEdits.set(listOf(first), warm).apply(p)
        assertEquals(2, FilterEdits.others(one, listOf(first), warm))
        val all = FilterEdits.setAll(warm).apply(one)
        assertEquals(0, FilterEdits.others(all, listOf(first), warm))
        val less = FilterEdits.strength(listOf(first), 0.3f).apply(all)
        assertEquals(listOf(0.3f, 1f, 1f), less.photos().map { it.filter?.strength })
        assertEquals(listOf(null, null, null), FilterEdits.setAll(null).apply(less).photos().map { it.filter })
    }
}
