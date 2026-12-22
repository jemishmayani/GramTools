package com.insula.gramtools.core.model

/**
 * Which parts of a photo stay when its background is taken away: [size] × [size] values from 0
 * (goes) to 1 (stays), stretched over the whole photo whatever its shape.
 */
class CutMask(val size: Int, private val values: FloatArray) {
    init {
        require(size > 1 && values.size == size * size) { "A mask of $size needs ${size * size} values" }
    }

    /** What's in either stays. */
    fun with(other: CutMask): CutMask = merged(other) { a, b -> maxOf(a, b) }

    /** What's in [other] goes. */
    fun without(other: CutMask): CutMask = merged(other) { a, b -> minOf(a, 1f - b) }

    private inline fun merged(other: CutMask, how: (Float, Float) -> Float): CutMask {
        require(other.size == size) { "Masks of different sizes" }
        return CutMask(size, FloatArray(values.size) { how(values[it], other.values[it]) })
    }

    /** True when next to nothing would be left of the photo. */
    val isEmpty: Boolean get() = values.count { it > 0.5f } < values.size / 2_000

    /**
     * How much of each pixel in row [y] of a photo [width] × [height] stays, into [row]. Between the
     * mask's points it's blended, then tightened, so the edge is smooth without a halo of background.
     */
    fun row(y: Int, width: Int, height: Int, row: FloatArray) {
        val v = ((y + 0.5f) / height * size - 0.5f).coerceIn(0f, size - 1f)
        val y0 = v.toInt().coerceAtMost(size - 2)
        val fy = v - y0
        val top = y0 * size
        val bottom = top + size
        for (x in 0 until width) {
            val u = ((x + 0.5f) / width * size - 0.5f).coerceIn(0f, size - 1f)
            val x0 = u.toInt().coerceAtMost(size - 2)
            val fx = u - x0
            val a = values[top + x0] * (1f - fx) + values[top + x0 + 1] * fx
            val b = values[bottom + x0] * (1f - fx) + values[bottom + x0 + 1] * fx
            val t = ((a * (1f - fy) + b * fy - SOFT) / (1f - 2f * SOFT)).coerceIn(0f, 1f)
            row[x] = t * t * (3f - 2f * t)
        }
    }

    private companion object {
        /** Anything this close to gone or kept is taken as gone or kept. */
        const val SOFT = 0.2f
    }
}
