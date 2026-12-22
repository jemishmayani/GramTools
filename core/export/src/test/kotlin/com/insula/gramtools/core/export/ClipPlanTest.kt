package com.insula.gramtools.core.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClipPlanTest {
    private fun frame(vararg m: Pair<String, Int>) = m.map { ClipMoment(it.first, it.second * 33L) }.toSet()

    @Test
    fun clipsOneAfterAnotherNeedNothingFirst() {
        val p = ClipPlan(List(90) { if (it < 45) frame("a" to it) else frame("b" to it) }, 30)
        assertTrue(p.ahead.isEmpty())
        assertEquals(listOf("a"), p.doneIn(44))
        assertEquals(listOf("b"), p.doneIn(89))
    }

    @Test
    fun aTransitionOnlyNeedsTheEndOfTheClipBefore() {
        // a: 0..104, b: 90..194, c: 180..269, each coming in over the last 15 frames of the one before.
        val frames = List(270) { i ->
            listOfNotNull(("a" to i).takeIf { i < 105 }, ("b" to i - 90).takeIf { i in 90..194 }, ("c" to i - 180).takeIf { i >= 180 }).toTypedArray().let { frame(*it) }
        }
        val p = ClipPlan(frames, 30)
        assertEquals(mapOf("a" to (90..104).map { it * 33L }.toSet(), "b" to (90..104).map { it * 33L }.toSet()), p.ahead)
        assertEquals(listOf("a"), p.doneIn(89), "its decoder is let go before the next clip's is needed for long")
        assertTrue(p.doneIn(104).isEmpty())
        // While the video is made, at most one clip a frame is decoded.
        frames.forEach { f -> assertTrue(f.count { p.ahead[it.name]?.contains(it.ms) != true } <= 1) }
    }

    @Test
    fun aCollageIsDecodedWhole() {
        val p = ClipPlan(List(60) { i -> if (i < 40) frame("a" to i, "b" to i) else frame("a" to i) }, 30)
        assertEquals(setOf("a", "b"), p.ahead.keys)
        assertEquals(60, p.ahead.getValue("a").size)
        val long = ClipPlan(List(900) { i -> if (i < 200) frame("a" to i, "b" to i) else if (i < 500) frame("a" to i) else frame("b" to i) }, 30)
        assertEquals(setOf("a", "b"), long.ahead.keys)
    }

    @Test
    fun oneClipCutInTwoWithATransition() {
        // The same file twice: the first part's end and the second part's start overlap.
        val frames = List(200) { i -> if (i < 90) frame("a" to i) else if (i < 105) frame("a" to i, "a" to i + 300) else frame("a" to i + 300) }
        val p = ClipPlan(frames, 30)
        assertEquals(30, p.ahead.getValue("a").size)
        assertEquals(listOf("a"), p.doneIn(199))
    }

    @Test
    fun aClipThatCannotBeDecodedAsItGoesIsDecodedFirst() {
        val p = ClipPlan(List(10) { frame("a" to it) }, 30, broken = setOf("a"))
        assertEquals(10, p.ahead.getValue("a").size)
        assertTrue(p.doneIn(9).isEmpty())
    }
}
