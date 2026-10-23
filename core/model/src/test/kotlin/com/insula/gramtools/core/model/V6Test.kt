package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class V6Test {
    @Test
    fun blendModeRoundTripsOnEveryLayerType() {
        val p = fullFixtureProject()
        val blended = p.copy(layers = p.layers.map { n ->
            when (n) {
                is ShapeNode -> n.copy(blend = BlendMode.MULTIPLY)
                is ImageNode -> n.copy(blend = BlendMode.SCREEN)
                is TextNode -> n.copy(blend = BlendMode.OVERLAY)
                is GroupNode -> n.copy(blend = BlendMode.LUMINOSITY)
                is CollageNode -> n.copy(blend = BlendMode.HARD_LIGHT)
            }
        })
        assertEquals(blended, ProjectJson.decode(ProjectJson.encode(blended)))
    }

    @Test
    fun olderLayersLoadAsNormal() {
        val loaded = ProjectJson.decode(javaClass.getResource("/fixtures/project-v5.json")!!.readText())
        assertEquals(setOf(BlendMode.NORMAL), loaded.layers.map { it.blend }.toSet())
    }
}
