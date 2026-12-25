package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schema v25: filters on photos and clips. */
class V25Test {
    /** What a filter makes of one color, 0 to 255 each. */
    private fun FloatArray.on(r: Float, g: Float, b: Float): List<Float> = (0..2).map { i -> this[i * 5] * r + this[i * 5 + 1] * g + this[i * 5 + 2] * b + this[i * 5 + 3] * 255f + this[i * 5 + 4] }

    @Test
    fun everyFilterHasItsOwnNameAndLook() {
        val all = PhotoFilters.all
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        assertEquals(all.size, all.map { f -> f.matrix.toList() }.toSet().size)
        for (f in all) {
            assertEquals(20, f.matrix.size)
            assertEquals(listOf(0f, 0f, 0f, 1f, 0f), f.matrix.toList().drop(15), "${f.name} leaves see-through parts alone")
            // A mid grey stays a mid grey, more or less: no filter ruins a photo.
            assertTrue(f.matrix.on(128f, 128f, 128f).all { it in 90f..175f }, "${f.name}: ${f.matrix.on(128f, 128f, 128f)}")
        }
    }

    @Test
    fun blackAndWhiteFiltersHaveNoColor() {
        for (id in listOf("mono", "noir")) {
            val (r, g, b) = PhotoFilter(id).matrix!!.on(200f, 90f, 40f)
            assertEquals(r, g, 0.01f)
            assertEquals(g, b, 0.01f)
        }
        val (r, _, b) = PhotoFilter("warm").matrix!!.on(128f, 128f, 128f)
        assertTrue(r > b + 10f)
        val (r2, _, b2) = PhotoFilter("cool").matrix!!.on(128f, 128f, 128f)
        assertTrue(b2 > r2 + 10f)
    }

    @Test
    fun strengthGoesFromNothingToAllOfIt() {
        assertNull(PhotoFilter("vivid", 0f).matrix)
        assertContentEquals(PhotoFilters.byId("vivid")!!.matrix, PhotoFilter("vivid").matrix)
        val half = PhotoFilter("mono", 0.5f).matrix!!.on(200f, 100f, 50f)
        val full = PhotoFilter("mono").matrix!!.on(200f, 100f, 50f)
        assertEquals((200f + full[0]) / 2f, half[0], 0.01f)
        assertFailsWith<IllegalArgumentException> { PhotoFilter("mono", 1.2f) }
    }

    /** A design from a later version may use a filter this one hasn't got: the photo shows as it is. */
    @Test
    fun anUnknownFilterChangesNothing() {
        assertNull(PhotoFilter("from-the-future").matrix)
    }

    @Test
    fun designsFromBeforeFiltersHaveNone() {
        val text = requireNotNull(javaClass.getResource("/fixtures/project-v24.json")).readText()
        val photo = ProjectJson.load(text).project.layers.filterIsInstance<ImageNode>().first()
        assertNull(photo.filter)
        val now = ProjectJson.load(ProjectJson.encode(fullFixtureProject())).project.layers.filterIsInstance<ImageNode>().first()
        assertEquals(PhotoFilter("film", 0.75f), assertNotNull(now.filter))
    }
}
