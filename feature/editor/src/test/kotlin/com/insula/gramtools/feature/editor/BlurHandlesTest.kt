package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.BlurEffect
import com.insula.gramtools.core.model.BlurType
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlurHandlesTest {
    @Test
    fun motionArrowFollowsAngleAndDraggingSetsIt() {
        val e = BlurEffect(type = BlurType.MOTION, angle = 0f)
        val (kind, tip) = BlurHandles.handles(e, 200f, 100f).single()
        assertEquals(BlurHandleKind.ANGLE, kind)
        assertEquals(Vec2(135f, 50f), tip) // right of center by 35% of the shorter side
        val down = BlurHandles.dragged(e, BlurHandleKind.ANGLE, Vec2(100f, 90f), 200f, 100f)
        assertEquals(90f, down.angle, 0.01f)
    }

    @Test
    fun zoomCenterMovesFreelyInsideTheLayer() {
        val e = BlurEffect(type = BlurType.ZOOM)
        val moved = BlurHandles.dragged(e, BlurHandleKind.CENTER, Vec2(50f, 300f), 200f, 100f)
        assertEquals(Vec2(0.25f, 1f), moved.center) // clamped to the layer
    }

    @Test
    fun tiltShiftBandMovesResizesAndTurns() {
        val e = BlurEffect(type = BlurType.TILT_SHIFT, center = Vec2(0.5f, 0.5f), focusSize = 0.2f)
        assertEquals(4, BlurHandles.handles(e, 200f, 100f).size) // center, two edges, angle
        val moved = BlurHandles.dragged(e, BlurHandleKind.CENTER, Vec2(40f, 25f), 200f, 100f)
        assertEquals(Vec2(0.2f, 0.25f), moved.center) // anywhere now
        val wider = BlurHandles.dragged(e, BlurHandleKind.BAND_TOP, Vec2(170f, 20f), 200f, 100f)
        assertEquals(0.6f, wider.focusSize, 0.001f) // 30 px across a horizontal band
        // The angle handle sits at the band's far end: dragging it straight above the center makes the band vertical.
        val turned = BlurHandles.dragged(e, BlurHandleKind.ANGLE, Vec2(100f, 0f), 200f, 100f)
        assertEquals(90f, turned.angle, 0.01f)
        val tilted = turned.copy(focusSize = 0.2f)
        val widerTilted = BlurHandles.dragged(tilted, BlurHandleKind.BAND_TOP, Vec2(130f, 50f), 200f, 100f)
        assertEquals(0.6f, widerTilted.focusSize, 0.001f) // measured across the turned band
        assertTrue(BlurHandles.handles(BlurEffect(), 200f, 100f).isEmpty()) // soft blur: no markers
    }
}
