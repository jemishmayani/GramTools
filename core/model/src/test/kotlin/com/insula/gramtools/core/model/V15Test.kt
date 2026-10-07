package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class V15Test {
    private val v14 = javaClass.getResource("/fixtures/project-v14.json")!!.readText()

    @Test
    fun arrowHeadsBecomeHeadStyles() {
        val withArrow = v14.replaceFirst(
            "\"arrow\": null",
            """"arrow": {"startHead":"CIRCLE","endHead":"OPEN","curve":0.4,"thickness":12.0,"headSize":5.0,"line":"DASHED","roundEnds":false}""",
        )
        val loaded = ProjectJson.load(withArrow)
        assertTrue(loaded.wasMigrated)
        val arrow = loaded.project.layers.filterIsInstance<ShapeNode>().first { it.arrow != null }.arrow!!
        assertEquals(HeadStyle(ArrowHead.CIRCLE, size = 5f), arrow.start)
        assertEquals(HeadStyle(ArrowHead.OPEN, size = 5f), arrow.end)
        assertEquals(0.4f, arrow.curve)
        assertEquals(12f, arrow.thickness)
        assertEquals(LineStyle.DASHED, arrow.line)
        assertFalse(arrow.roundEnds)
        assertFalse(arrow.usesPath)
    }

    @Test
    fun customPathRoundTrips() {
        val style = ArrowStyle(custom = true, points = listOf(Vec2(0f, 0f), Vec2(0.5f, 1f), Vec2(1f, 0.2f)), smoothness = 0.2f,
            start = HeadStyle(ArrowHead.STAR, size = 4f, width = 1.4f, hollow = true, angle = 15f))
        assertTrue(style.usesPath)
        val json = ProjectJson.json.encodeToString(ArrowStyle.serializer(), style)
        assertEquals(style, ProjectJson.json.decodeFromString(ArrowStyle.serializer(), json))
    }
}
