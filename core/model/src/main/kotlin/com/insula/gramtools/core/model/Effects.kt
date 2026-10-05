package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/** A border drawn inside the layer's outline, so it never changes size or alignment. */
@Serializable
data class Border(
    val width: Float,
    val color: Color,
    /** Where the border sits relative to the outline (v3). */
    val position: BorderPosition = BorderPosition.INSIDE,
) {
    init {
        require(width >= 0f) { "Border width cannot be negative" }
    }
}

/**
 * INSIDE keeps the layer's visible size (the border covers the edge of the content);
 * OUTSIDE adds the border around it; CENTER straddles the outline.
 */
@Serializable
enum class BorderPosition { INSIDE, CENTER, OUTSIDE }
/** A soft drop shadow under the layer's outline. [blur] and [offset] are in artboard pixels. */
@Serializable
data class Shadow(
    val color: Color,
    val blur: Float = 24f,
    val offset: Vec2 = Vec2(0f, 12f),
) {
    init {
        require(blur >= 0f) { "Shadow blur cannot be negative" }
    }
}

/** Non-destructive photo adjustments. Tone values run −1..1 with 0 meaning unchanged. */
@Serializable
data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    /** Blur radius in artboard pixels. */
    val blur: Float = 0f,
) {
    init {
        listOf(brightness, contrast, saturation, warmth).forEach { require(it in -1f..1f) { "Adjustment out of range: $it" } }
        require(blur >= 0f) { "Blur cannot be negative" }
    }

    /** True when only blur (or nothing) is set, so no color matrix is needed. */
    val isNeutralColor: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f
}

/** Outline an image is clipped to. */
@Serializable
enum class MaskShape { RECT, ELLIPSE, ARCH, HEXAGON }

/** The visible part of the source photo, as 0..1 fractions of its upright size. */
@Serializable
data class ImageCrop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    init {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && left < right && top < bottom) {
            "Invalid crop $left,$top,$right,$bottom"
        }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val Full = ImageCrop()
    }
}

/** Mask outlines in a layer's local box, shared by hit testing and drawing. */
object MaskGeometry {
    /** Flat-top hexagon touching all four sides of the box. */
    fun hexagon(w: Float, h: Float): List<Vec2> = listOf(
        Vec2(w * 0.25f, 0f), Vec2(w * 0.75f, 0f), Vec2(w, h / 2f),
        Vec2(w * 0.75f, h), Vec2(w * 0.25f, h), Vec2(0f, h / 2f),
    )

    /** An arch: a rectangle whose top is a half circle as wide as the box (capped by its height). */
    fun archRadius(w: Float, h: Float): Float = minOf(w / 2f, h)
}
