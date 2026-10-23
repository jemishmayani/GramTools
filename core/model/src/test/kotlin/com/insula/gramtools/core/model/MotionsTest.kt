package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MotionsTest {
    private fun atRest(s: MotionState?, why: String) {
        assertNotNull(s, why)
        assertTrue(abs(s.dx) < 1e-3f && abs(s.dy) < 1e-3f, "$why: moved $s")
        assertTrue(abs(s.scaleX - 1f) < 1e-3f && abs(s.scaleY - 1f) < 1e-3f, "$why: scaled $s")
        assertTrue(abs(s.rotation) < 1e-3f && abs(s.opacity - 1f) < 1e-3f && s.blur < 1e-3f, "$why: $s")
        assertTrue(s.reveal == null || s.reveal.fraction >= 1f, "$why: wiped $s")
        assertNull(s.pieces, why)
    }

    @Test
    fun everyPresetEndsItsEntranceAndStartsItsExitAtRest() {
        for (preset in Motions.Moves) for (strength in listOf(0f, 1f, 2f)) for (easing in Easing.entries.filter { it != Easing.HOLD }) {
            val m = Motion(preset, durationMs = 500, strength = strength, easing = easing)
            val a = LayerAnimation(enter = m, exit = m)
            atRest(Motions.stateAt(a, 500, 2000), "$preset in, $strength, $easing")
            atRest(Motions.stateAt(a, 1500, 2000), "$preset out, $strength, $easing")
            atRest(Motions.stateAt(a, 1000, 2000), "$preset middle")
            // And the raw preset is at rest at the end of its travel.
            val end = Motions.preset(m, 1f, 1f)
            assertTrue(abs(end.dx) + abs(end.dy) + abs(end.rotation) < 1e-3f && abs(end.opacity - 1f) < 1e-3f, "$preset at 1: $end")
        }
    }

    @Test
    fun entrancesStartAwayAndExitsEndAway() {
        val rise = LayerAnimation(enter = Motion("rise", durationMs = 400, easing = Easing.LINEAR), exit = Motion("fade", durationMs = 400, easing = Easing.LINEAR))
        val first = Motions.stateAt(rise, 0, 2000)!!
        assertEquals(0f, first.opacity, 1e-3f)
        assertTrue(first.dy > 0f, "rise starts below")
        val half = Motions.stateAt(rise, 200, 2000)!!
        assertTrue(half.dy in 1f..first.dy, "halfway up")
        assertEquals(0.5f, Motions.stateAt(rise, 1800, 2000)!!.opacity, 1e-3f)
        assertEquals(0f, Motions.stateAt(rise, 2000, 2000)!!.opacity, 1e-3f)
    }

    @Test
    fun delaysHoldTheLayerAwayUntilItsTurn() {
        val a = LayerAnimation(enter = Motion("fade", durationMs = 300, delayMs = 500))
        assertEquals(0f, Motions.stateAt(a, 400, 3000)!!.opacity)
        assertTrue(Motions.stateAt(a, 650, 3000)!!.opacity in 0.01f..0.99f)
        atRest(Motions.stateAt(a, 800, 3000), "after")
    }

    @Test
    fun layersShowOnlyBetweenTheirStartAndEnd() {
        val a = LayerAnimation(startMs = 1000, endMs = 2000)
        assertNull(Motions.stateAt(a, 999, 5000))
        atRest(Motions.stateAt(a, 1500, 5000), "on")
        assertNull(Motions.stateAt(a, 2000, 5000))
        assertNull(Motions.stateAt(a, 2500, 5000))
        // A layer running to the design's end is still there on its last frame.
        atRest(Motions.stateAt(LayerAnimation(startMs = 1000), 5000, 5000), "last frame")
    }

    @Test
    fun stillDesignsAndLayersWithoutAnimationNeverMove() {
        atRest(Motions.stateAt(null, 300, 5000), "no animation")
        atRest(Motions.stateAt(LayerAnimation(enter = Motion("rise")), 0, 0), "still design")
    }

    @Test
    fun stretchingTheDesignKeepsTheEntranceAtTheStartAndTheExitAtTheEnd() {
        val a = LayerAnimation(enter = Motion("fade", durationMs = 400, easing = Easing.LINEAR), exit = Motion("fade", durationMs = 400, easing = Easing.LINEAR))
        for (len in listOf(2000L, 5000L, 12000L)) {
            assertEquals(0.5f, Motions.stateAt(a, 200, len)!!.opacity, 1e-3f)
            assertEquals(0.5f, Motions.stateAt(a, len - 200, len)!!.opacity, 1e-3f)
            atRest(Motions.stateAt(a, len / 2, len), "middle of $len")
        }
    }

    @Test
    fun textPiecesArriveOneAfterAnother() {
        val a = LayerAnimation(enter = Motion("typewriter", durationMs = 1000, stagger = 0f, easing = Easing.LINEAR))
        val pieces = Motions.stateAt(a, 500, 3000)!!.pieces!!
        assertEquals(TextSplit.LETTER, pieces.split)
        val shown = (0 until 10).map { pieces.stateOf(it, 10).opacity }
        assertEquals(listOf(1f, 1f, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 0f), shown) // half way: the first half of the letters are typed
        // Before the entrance every piece is hidden; with full overlap they all move together.
        val before = Motions.stateAt(LayerAnimation(enter = Motion("rise-words", delayMs = 200)), 100, 3000)!!.pieces!!
        assertTrue((0 until 4).all { before.stateOf(it, 4).opacity == 0f })
        assertEquals(Motions.pieceProgress(0.3f, 0, 5, 1f), Motions.pieceProgress(0.3f, 4, 5, 1f))
    }

    @Test
    fun anyPresetCanRunByWordOnText() {
        val a = LayerAnimation(enter = Motion("pop", durationMs = 800, by = TextSplit.WORD))
        val pieces = Motions.stateAt(a, 300, 2000)!!.pieces!!
        assertEquals(TextSplit.WORD, pieces.split)
        assertTrue(pieces.stateOf(0, 3).scaleX > pieces.stateOf(2, 3).scaleX, "the first word is further along")
    }

    @Test
    fun loopsRepeatAndStayNearRest() {
        for (preset in Motions.Loops) {
            val m = Motion(preset, durationMs = 1000)
            val a = Motions.loop(m, 0.25f, 1f)
            val b = Motions.loop(m, 0.25f + 1f - 1f, 1f)
            assertEquals(a, b, preset)
            val s = Motions.stateAt(LayerAnimation(loop = m), 1250, 5000)!!
            assertEquals(a.dy, s.dy, 1e-3f, "$preset repeats every cycle")
            assertTrue(abs(s.dy) < 40f && abs(s.scaleX - 1f) < 0.3f && s.opacity > 0.1f, "$preset stays near rest: $s")
        }
    }
}
