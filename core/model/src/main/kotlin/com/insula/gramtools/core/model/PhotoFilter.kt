package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * A ready-made color style on a photo or clip: which one ([id], from [PhotoFilters]) and how much of
 * it shows ([strength], 0 to 1). Kept apart from [Adjustments], which go on top.
 */
@Serializable
data class PhotoFilter(val id: String, val strength: Float = 1f) {
    init {
        require(strength in 0f..1f) { "Filter strength out of range: $strength" }
    }

    /**
     * What it does to every color, or null when it changes nothing (none of it shows, or a filter
     * this version doesn't know): 4 rows of 5 numbers, for red, green, blue and see-through, each
     * from the four of the photo (0 to 255) and a constant.
     */
    val matrix: FloatArray?
        get() {
            val full = PhotoFilters.byId(id)?.matrix ?: return null
            if (strength <= 0f) return null
            return FloatArray(20) { i -> PhotoFilters.SAME[i] + (full[i] - PhotoFilters.SAME[i]) * strength }
        }
}

/** The filters to choose from, in the order they're shown. */
object PhotoFilters {
    class Filter(val id: String, val name: String, val matrix: FloatArray)

    internal val SAME = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

    // How bright each color looks to the eye.
    private const val R = 0.2126f
    private const val G = 0.7152f
    private const val B = 0.0722f

    /** One after the other: [this], then [next]. */
    private infix fun FloatArray.then(next: FloatArray): FloatArray = FloatArray(20) { i ->
        val row = i / 5
        val col = i % 5
        var v = if (col == 4) next[row * 5 + 4] else 0f
        for (k in 0..3) v += next[row * 5 + k] * this[k * 5 + col]
        v
    }

    /** 0 = no color, 1 = as it is, more = stronger colors. */
    private fun color(s: Float) = floatArrayOf(
        R + (1 - R) * s, G * (1 - s), B * (1 - s), 0f, 0f,
        R * (1 - s), G + (1 - G) * s, B * (1 - s), 0f, 0f,
        R * (1 - s), G * (1 - s), B + (1 - B) * s, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Contrast around the middle, then [lift] brighter (0 to 255). */
    private fun contrast(c: Float, lift: Float = 0f): FloatArray = tint(c, c, c, 128f * (1 - c) + lift)

    /** Each color times its own number, plus [r0], [g0], [b0]. */
    private fun tint(r: Float, g: Float, b: Float, r0: Float = 0f, g0: Float = r0, b0: Float = r0) = floatArrayOf(
        r, 0f, 0f, 0f, r0, 0f, g, 0f, 0f, g0, 0f, 0f, b, 0f, b0, 0f, 0f, 0f, 1f, 0f,
    )

    val all: List<Filter> = listOf(
        Filter("vivid", "Vivid", color(1.25f) then contrast(1.12f, 2f)),
        Filter("bright", "Bright", color(1.08f) then contrast(1.02f, 16f)),
        Filter("warm", "Warm", color(1.1f) then tint(1.07f, 1.01f, 0.9f, 4f, 2f, -2f)),
        Filter("golden", "Golden", color(0.95f) then tint(1.12f, 1.02f, 0.78f, 8f, 4f, 0f) then contrast(1.05f)),
        Filter("cool", "Cool", color(1.05f) then tint(0.93f, 1.01f, 1.09f, 0f, 2f, 6f)),
        Filter("crisp", "Crisp", color(0.88f) then tint(0.98f, 1f, 1.04f) then contrast(1.2f, 4f)),
        Filter("soft", "Soft", color(0.88f) then contrast(0.86f, 14f) then tint(1.02f, 1f, 0.99f, 2f)),
        Filter("faded", "Faded", color(0.72f) then contrast(0.82f, 12f) then tint(1.01f, 1f, 0.97f, 6f, 6f, 10f)),
        // Shadows go blue-green while skin and lights stay warm.
        Filter("film", "Film", color(0.9f) then contrast(1.1f) then tint(1.06f, 0.99f, 0.88f, -6f, 4f, 16f)),
        Filter("rose", "Rose", color(0.95f) then tint(1.05f, 0.95f, 0.99f, 10f, 4f, 8f)),
        Filter("moody", "Moody", color(0.7f) then contrast(1.18f, -14f) then tint(0.96f, 1f, 1.02f, 0f, 2f, 4f)),
        Filter("mono", "Mono", color(0f)),
        Filter("noir", "Noir", color(0f) then contrast(1.4f, -8f)),
        Filter("sepia", "Sepia", color(0f) then tint(1.05f, 0.94f, 0.76f, 8f, 4f, 0f)),
    )

    fun byId(id: String): Filter? = all.firstOrNull { it.id == id }
}
