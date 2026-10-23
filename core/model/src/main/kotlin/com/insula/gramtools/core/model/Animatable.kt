package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * A property that can change over time.
 *
 * With no keyframes, [value] is used at every time. With keyframes, the value is
 * interpolated between them and [value] is ignored.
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
    LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, HOLD,

    /** v19: goes a little past the end, then settles back. */
    BACK_OUT,

    /** v19: overshoots and wobbles to rest, like a spring. */
    SPRING,

    /** v19: quick start, long gentle finish (the default for presets). */
    SMOOTH;

    /** Maps linear progress 0..1 to eased progress 0..1. */
    fun transform(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> x
            EASE_IN -> x * x * x
            EASE_OUT -> 1f - (1f - x).let { it * it * it }
            EASE_IN_OUT -> if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
            HOLD -> 0f
            BACK_OUT -> if (x >= 1f) 1f else (x - 1f).let { y -> 1f + BACK_C3 * y * y * y + BACK_C1 * y * y }
            SPRING -> if (x >= 1f) 1f else 1f - kotlin.math.exp(-6.5f * x) * kotlin.math.cos(4.5f * kotlin.math.PI.toFloat() * x)
            SMOOTH -> CubicBezier.SMOOTH.at(x)
        }
    }
}

private const val BACK_C1 = 1.70158f
private const val BACK_C3 = BACK_C1 + 1f

/** A CSS-style cubic-bezier timing curve from (0,0) to (1,1) through control points (x1,y1), (x2,y2). */
internal class CubicBezier(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    private fun coord(t: Float, a: Float, b: Float): Float {
        val u = 1f - t
        return 3f * u * u * t * a + 3f * u * t * t * b + t * t * t
    }

    /** y at [x], finding the curve's t for x by bisection (monotonic in x for 0 <= x1, x2 <= 1). */
    fun at(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        var lo = 0f
        var hi = 1f
        repeat(24) {
            val mid = (lo + hi) / 2f
            if (coord(mid, x1, x2) < x) lo = mid else hi = mid
        }
        return coord((lo + hi) / 2f, y1, y2)
    }

    companion object {
        val SMOOTH = CubicBezier(0.2f, 0f, 0f, 1f)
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
