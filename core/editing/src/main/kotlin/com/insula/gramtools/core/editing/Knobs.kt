package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Fill

/**
 * One adjustable setting of a look or style, shown only where it means something: a Glow has a
 * glow color and size, a Polaroid a frame, "None" nothing. [get] reads it from a [T]; [set]
 * returns a [T] with it changed.
 */
sealed interface Knob<T> {
    val id: String
    val label: String

    /** A number on a slider; [display] turns the value into what's shown next to it. */
    class Slider<T>(
        override val id: String,
        override val label: String,
        val range: ClosedFloatingPointRange<Float>,
        val display: (Float) -> String,
        val get: (T) -> Float,
        val set: (T, Float) -> T,
    ) : Knob<T>

    /** A color (or gradient, when [gradients]). */
    class Paint<T>(
        override val id: String,
        override val label: String,
        val get: (T) -> Fill,
        val set: (T, Fill) -> T,
        val gradients: Boolean = true,
    ) : Knob<T>

    /** A direction in degrees (0 = right, 90 = down). */
    class Angle<T>(
        override val id: String,
        override val label: String,
        val get: (T) -> Float,
        val set: (T, Float) -> T,
        val default: Float = 90f,
    ) : Knob<T>
}

/** "12.5%" for a fraction. */
fun percent(v: Float): String = "%.1f%%".format(v * 100f)

/** "35%" for a 0..1 strength. */
fun wholePercent(v: Float): String = "${(v * 100f).toInt()}%"
