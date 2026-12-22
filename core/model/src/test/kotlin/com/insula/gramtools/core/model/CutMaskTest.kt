package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CutMaskTest {
    /** Stays from column [from] until [to]. */
    private fun columns(from: Int, to: Int) = CutMask(64, FloatArray(64 * 64) { if (it % 64 in from until to) 1f else 0f })

    private fun CutMask.at(x: Int, width: Int = 64) = FloatArray(width).also { row(0, width, width, it) }[x]

    @Test
    fun tapsAddAndTakeAway() {
        val both = columns(0, 10).with(columns(20, 30))
        assertEquals(listOf(1f, 0f, 1f), listOf(both.at(5), both.at(15), both.at(25)))
        val less = both.without(columns(0, 5))
        assertEquals(listOf(0f, 1f, 1f), listOf(less.at(2), less.at(7), less.at(25)))
        assertTrue(both.without(both).isEmpty)
        assertFalse(both.isEmpty)
    }

    @Test
    fun aLargePhotoGetsASmoothTightEdge() {
        val row = FloatArray(1024).also { columns(32, 64).row(3, 1024, 512, it) }
        assertEquals(0f, row[500])
        assertEquals(1f, row[523])
        assertTrue((501..522).all { row[it] >= row[it - 1] }, "the edge only rises")
        assertTrue(row.count { it > 0f && it < 1f } in 4..16, "about one point of the mask wide")
        assertEquals(1f, row.last())
    }
}
