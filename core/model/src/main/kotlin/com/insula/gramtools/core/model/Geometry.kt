package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/** A point or vector in artboard pixels (or a 0..1 fraction where documented). */
@Serializable
data class Vec2(val x: Float, val y: Float) {
    companion object {
        val Zero = Vec2(0f, 0f)
        val One = Vec2(1f, 1f)
        val Center = Vec2(0.5f, 0.5f)
    }
}

/** A size in artboard pixels. */
@Serializable
data class Size(val width: Float, val height: Float)

/** An exact pixel size, used for slides. */
@Serializable
data class PixelSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "PixelSize must be positive, was ${width}x$height" }
    }
}

/** An axis-aligned rectangle in artboard pixels. */
data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}
