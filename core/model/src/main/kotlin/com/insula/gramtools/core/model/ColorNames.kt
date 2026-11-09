package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Everyday names for colors, so TalkBack can say "light blue" instead of a code. */
object ColorNames {
    /** A short name for the color [argb] (its see-through part is ignored). */
    fun describe(argb: Int): String {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val d = hi - lo
        val l = (hi + lo) / 2f
        val s = if (d == 0f) 0f else d / (1f - abs(2f * l - 1f))
        if (s < 0.15f || d < 0.08f) {
            return when {
                l < 0.12f -> "black"
                l < 0.35f -> "dark gray"
                l < 0.65f -> "gray"
                l < 0.9f -> "light gray"
                else -> "white"
            }
        }
        var h = when (hi) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (h < 0f) h += 360f
        val base = when {
            h < 15f || h >= 335f -> "red"
            h < 45f -> if (l < 0.35f) "brown" else "orange"
            h < 70f -> if (l < 0.3f) "olive" else "yellow"
            h < 160f -> "green"
            h < 200f -> "teal"
            h < 255f -> "blue"
            h < 290f -> "purple"
            else -> "pink"
        }
        return when {
            base == "brown" || base == "olive" -> base
            l < 0.3f -> "dark $base"
            l > 0.75f -> "light $base"
            else -> base
        }
    }
}
