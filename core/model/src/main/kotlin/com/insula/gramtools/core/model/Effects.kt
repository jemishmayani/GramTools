package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/** A border drawn inside the layer's outline, so it never changes size or alignment. */
@Serializable
data class Border(
    val width: Float,
    val color: Color,
    /** Where the border sits relative to the outline (v3). */
    val position: BorderPosition = BorderPosition.INSIDE,
    /** v5: a gradient instead of [color] when set. */
    val fill: Fill? = null,
) {
    /** What to paint with: the gradient if set, else the solid color. */
    val paint: Fill get() = fill ?: Fill.Solid(color)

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
    /** v10: a gradient shadow; null means the solid [color]. */
    val fill: Fill? = null,
) {
    val paint: Fill get() = fill ?: Fill.Solid(color)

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
) {
    init {
        listOf(brightness, contrast, saturation, warmth).forEach { require(it in -1f..1f) { "Adjustment out of range: $it" } }
    }

    /** True when nothing is set, so no color matrix is needed. (Blur is its own effect since v5.) */
    val isNeutralColor: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f
}

/**
 * Outline an image is clipped to. v5 adds POLYGON (3–12 sides), STAR (points and inner depth),
 * HEART and SPEECH (a bubble with a tail). HEXAGON stays for older projects.
 */
@Serializable
enum class MaskShape { RECT, ELLIPSE, ARCH, HEXAGON, POLYGON, STAR, HEART, SPEECH }

/** v5: blur as its own effect with several kinds. [amount] is in artboard pixels. */
@Serializable
data class BlurEffect(
    val type: BlurType = BlurType.SOFT,
    val amount: Float = 12f,
    /** MOTION: direction in degrees. */
    val angle: Float = 0f,
    /** ZOOM: the still point; TILT_SHIFT: middle of the sharp band. 0..1 of the layer. */
    val center: Vec2 = Vec2.Center,
    /** TILT_SHIFT: height of the sharp band, 0..1 of the layer. */
    val focusSize: Float = 0.3f,
) {
    init {
        require(amount >= 0f) { "Blur amount cannot be negative" }
        require(focusSize in 0f..1f) { "Focus size must be within 0..1" }
    }
}

@Serializable
enum class BlurType { SOFT, MOTION, ZOOM, TILT_SHIFT }

/** The visible part of the source photo, as 0..1 fractions of its upright size. */
@Serializable
data class ImageCrop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    init {
        // A hair of tolerance: crop maths in floats can land a tiny bit past 0 or 1 (e.g. 0.7 + 0.3).
        // Being strict there crashed the editor on an otherwise valid crop.
        require(
            left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
                left >= -EPSILON && top >= -EPSILON && right <= 1f + EPSILON && bottom <= 1f + EPSILON &&
                left < right && top < bottom,
        ) { "Invalid crop $left,$top,$right,$bottom" }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val Full = ImageCrop()
        const val EPSILON = 1e-3f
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

    /** Regular polygon with [sides] corners, point up, stretched to the box. */
    fun polygon(w: Float, h: Float, sides: Int): List<Vec2> {
        val n = sides.coerceIn(3, 12)
        return List(n) { i ->
            val a = -Math.PI / 2 + 2 * Math.PI * i / n
            Vec2((w / 2f * (1 + kotlin.math.cos(a))).toFloat(), (h / 2f * (1 + kotlin.math.sin(a))).toFloat())
        }
    }

    /** Star with [points] tips; [inner] is the inner radius as a fraction of the outer (0.1..0.95). */
    fun star(w: Float, h: Float, points: Int, inner: Float): List<Vec2> {
        val n = points.coerceIn(3, 12)
        val k = inner.coerceIn(0.1f, 0.95f)
        return List(n * 2) { i ->
            val a = -Math.PI / 2 + Math.PI * i / n
            val r = if (i % 2 == 0) 1f else k
            Vec2((w / 2f * (1 + r * kotlin.math.cos(a))).toFloat(), (h / 2f * (1 + r * kotlin.math.sin(a))).toFloat())
        }
    }
}
