package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ViewportTest {
    @Test
    fun screenAndArtboardMapBothWays() {
        val v = Viewport(zoom = 0.5f, panX = 100f, panY = 20f)
        assertEquals(Vec2(150f, 70f), v.toScreen(Vec2(100f, 100f)))
        assertEquals(Vec2(100f, 100f), v.toArtboard(Vec2(150f, 70f)))
    }

    @Test
    fun fitCentersTheArtboard() {
        // 1080×1350 into 400×800 with 20 px margins → zoom 360/1080.
        val v = Viewport.fit(1080f, 1350f, 400f, 800f, margin = 20f)
        assertEquals(1f / 3f, v.zoom, 1e-6f)
        assertEquals(20f, v.panX, 1e-3f)
        assertEquals((800f - 450f) / 2f, v.panY, 1e-3f)
    }

    @Test
    fun zoomKeepsFocusPointStill() {
        val v = Viewport(0.5f, 10f, 10f)
        val focus = Vec2(200f, 300f)
        val before = v.toArtboard(focus)
        val zoomed = v.zoomAround(focus, 3f)
        assertEquals(1.5f, zoomed.zoom)
        assertEquals(before.x, zoomed.toArtboard(focus).x, 1e-3f)
        assertEquals(before.y, zoomed.toArtboard(focus).y, 1e-3f)
        assertEquals(1f, Viewport.actualSize(v, focus).zoom, 1e-6f)
    }

    @Test
    fun zoomIsClamped() {
        assertEquals(Viewport.MAX_ZOOM, Viewport(4f, 0f, 0f).zoomAround(Vec2.Zero, 10f).zoom)
        assertEquals(Viewport.MIN_ZOOM, Viewport(0.1f, 0f, 0f).zoomAround(Vec2.Zero, 0.01f).zoom)
    }

    @Test
    fun visibleRegionIsClippedToArtboard() {
        val art = Rect(0f, 0f, 1000f, 1000f)
        assertEquals(Rect(200f, 100f, 600f, 900f), Viewport(1f, -200f, -100f).visibleRegion(400f, 800f, art))
        assertNull(Viewport(1f, 5000f, 0f).visibleRegion(400f, 800f, art))
    }
}
