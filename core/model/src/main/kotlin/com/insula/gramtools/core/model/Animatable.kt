package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * A property that can change over time.
 *
 * With no keyframes, [value] is used at every time. With keyframes, the value is
 * interpolated between them and [value] is ignored. Keyframes stay empty until Phase 6.
 */
@Serializable
data class Animatable<T>(
    val value: T,
    val keyframes: List<Keyframe<T>> = emptyList(),
) {
    init {
        require(keyframes.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs }) {
            "Keyframes must be sorted by strictly increasing time"
        }
    }

    val isAnimated: Boolean get() = keyframes.isNotEmpty()
}

/** [easing] shapes the transition from this keyframe to the next one. */
@Serializable
data class Keyframe<T>(
    val timeMs: Long,
    val value: T,
    val easing: Easing = Easing.LINEAR,
)

@Serializable
enum class Easing {
    LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, HOLD;

    /** Maps linear progress 0..1 to eased progress 0..1. */
    fun transform(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> x
            EASE_IN -> x * x * x
            EASE_OUT -> 1f - (1f - x).let { it * it * it }
            EASE_IN_OUT -> if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
            HOLD -> 0f
        }
    }
}

/** Evaluates the property at [timeMs] using [lerp] to blend two values by a 0..1 fraction. */
fun <T> Animatable<T>.valueAt(timeMs: Long, lerp: (T, T, Float) -> T): T {
    if (keyframes.isEmpty()) return value
    val first = keyframes.first()
    val last = keyframes.last()
    if (timeMs <= first.timeMs) return first.value
    if (timeMs >= last.timeMs) return last.value
    val nextIndex = keyframes.indexOfFirst { it.timeMs > timeMs }
    val a = keyframes[nextIndex - 1]
    val b = keyframes[nextIndex]
    val progress = (timeMs - a.timeMs).toFloat() / (b.timeMs - a.timeMs).toFloat()
    return lerp(a.value, b.value, a.easing.transform(progress))
}

fun Animatable<Float>.valueAt(timeMs: Long): Float =
    valueAt(timeMs) { a, b, f -> a + (b - a) * f }

fun Animatable<Vec2>.valueAt(timeMs: Long): Vec2 =
    valueAt(timeMs) { a, b, f -> Vec2(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f) }

fun <T> staticValue(value: T): Animatable<T> = Animatable(value)
