package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class V19Test {
    private fun samples(e: Easing) = (0..100).map { e.transform(it / 100f) }

    @Test
    fun newEasingsStartAtZeroAndEndAtOne() {
        for (e in listOf(Easing.BACK_OUT, Easing.SPRING, Easing.SMOOTH)) {
            assertEquals(0f, e.transform(0f), 1e-4f, "$e start")
            assertEquals(1f, e.transform(1f), 1e-4f, "$e end")
        }
    }

    @Test
    fun backAndSpringOvershootThenSettle() {
        assertTrue(samples(Easing.BACK_OUT).max() > 1.05f, "Back goes past the end")
        assertTrue(samples(Easing.SPRING).max() > 1.05f, "Spring overshoots")
        // Spring settles: the last tenth stays close to the end.
        assertTrue(samples(Easing.SPRING).takeLast(10).all { kotlin.math.abs(it - 1f) < 0.03f })
    }

    @Test
    fun smoothIsQuickThenGentleAndNeverGoesBack() {
        val s = samples(Easing.SMOOTH)
        assertTrue(s.zipWithNext().all { (a, b) -> b >= a - 1e-5f })
        assertTrue(Easing.SMOOTH.transform(0.3f) > 0.6f, "most of the move happens early")
    }

    @Test
    fun invalidTimingIsRefused() {
        assertFailsWith<IllegalArgumentException> { Motion("fade", durationMs = 0) }
        assertFailsWith<IllegalArgumentException> { Motion("fade", delayMs = -1) }
        assertFailsWith<IllegalArgumentException> { LayerAnimation(startMs = 500, endMs = 500) }
        assertTrue(LayerAnimation().isEmpty)
    }

    @Test
    fun olderDesignsLoadWithoutAnimation() {
        val text = requireNotNull(javaClass.getResource("/fixtures/project-v18.json")).readText()
        val p = ProjectJson.load(text).project
        fun all(n: Node): List<Node> = listOf(n) + when (n) {
            is GroupNode -> n.children.flatMap(::all)
            is CollageNode -> n.cells
            else -> emptyList()
        }
        assertTrue(p.layers.flatMap(::all).all { it.animation == null })
    }
}
