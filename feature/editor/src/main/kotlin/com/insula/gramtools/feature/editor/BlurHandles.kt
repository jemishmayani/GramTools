package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.BlurEffect
import com.insula.gramtools.core.model.BlurType
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class BlurHandleKind { ANGLE, CENTER, BAND_TOP, BAND_BOTTOM }

/**
 * On-photo controls for the Blur tool, in the layer's own coordinates (0..w × 0..h, the visible
 * part of the photo, which is how the blur effect measures center and band).
 */
object BlurHandles {
    /** Arrow length for motion blur, as a share of the layer's shorter side. */
    private const val ARROW = 0.35f

    fun handles(e: BlurEffect, w: Float, h: Float): List<Pair<BlurHandleKind, Vec2>> = when (e.type) {
        BlurType.MOTION -> {
            val r = Math.toRadians(e.angle.toDouble())
            val len = min(w, h) * ARROW
            listOf(BlurHandleKind.ANGLE to Vec2(w / 2f + (cos(r) * len).toFloat(), h / 2f + (sin(r) * len).toFloat()))
        }
        BlurType.ZOOM -> listOf(BlurHandleKind.CENTER to Vec2(e.center.x * w, e.center.y * h))
        BlurType.TILT_SHIFT -> {
            val mid = e.center.y * h
            val half = e.focusSize * h / 2f
            listOf(
                BlurHandleKind.CENTER to Vec2(w / 2f, mid),
                BlurHandleKind.BAND_TOP to Vec2(w * 0.85f, mid - half),
                BlurHandleKind.BAND_BOTTOM to Vec2(w * 0.85f, mid + half),
            )
        }
        BlurType.SOFT -> emptyList()
    }

    /** The blur after dragging [kind] to [p] (layer coordinates). */
    fun dragged(e: BlurEffect, kind: BlurHandleKind, p: Vec2, w: Float, h: Float): BlurEffect = when (kind) {
        BlurHandleKind.ANGLE -> {
            val deg = Math.toDegrees(atan2((p.y - h / 2f).toDouble(), (p.x - w / 2f).toDouble())).toFloat()
            e.copy(angle = (deg + 360f) % 360f)
        }
        BlurHandleKind.CENTER ->
            if (e.type == BlurType.TILT_SHIFT) e.copy(center = Vec2(e.center.x, (p.y / h).coerceIn(0f, 1f)))
            else e.copy(center = Vec2((p.x / w).coerceIn(0f, 1f), (p.y / h).coerceIn(0f, 1f)))
        BlurHandleKind.BAND_TOP, BlurHandleKind.BAND_BOTTOM ->
            e.copy(focusSize = (2f * abs(p.y - e.center.y * h) / h).coerceIn(0.02f, 1f))
    }
}
