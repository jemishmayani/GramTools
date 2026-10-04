package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.SnapLine
import com.insula.gramtools.core.model.Rect

/** Temporary feedback drawn over the canvas during a gesture (artboard pixels). */
data class GestureVisuals(
    val snapX: List<SnapLine> = emptyList(),
    val snapY: List<SnapLine> = emptyList(),
    val marquee: Rect? = null,
    /** Rotation angle shown while rotating. */
    val angle: Float? = null,
) {
    companion object {
        val None = GestureVisuals()
    }
}
