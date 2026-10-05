package com.insula.gramtools.core.render

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Main colors of a picture, for "From your design" color suggestions. */
object Palette {

    /**
     * Up to [max] distinct main colors of [bitmap], most prominent first. Colors are grouped into
     * coarse buckets; vivid colors count a little more than greys so suggestions aren't all neutral,
     * and near-duplicates are dropped.
     */
    fun dominant(bitmap: Bitmap, max: Int = 6): List<Int> {
        val step = max(1, max(bitmap.width, bitmap.height) / 64)
        val counts = HashMap<Int, Float>()
        val sums = HashMap<Int, IntArray>()
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                if ((c ushr 24) > 128) {
                    val r = c shr 16 and 0xFF
                    val g = c shr 8 and 0xFF
                    val b = c and 0xFF
                    val key = (r shr 5) shl 6 or ((g shr 5) shl 3) or (b shr 5)
                    val vivid = (max(r, max(g, b)) - min(r, min(g, b))) / 255f
                    counts[key] = (counts[key] ?: 0f) + 1f + vivid
                    val s = sums.getOrPut(key) { IntArray(4) }
                    s[0] += r; s[1] += g; s[2] += b; s[3]++
                }
                x += step
            }
            y += step
        }
        val picked = ArrayList<Int>()
        for (key in counts.entries.sortedByDescending { it.value }.map { it.key }) {
            val s = sums.getValue(key)
            val color = (0xFF shl 24) or ((s[0] / s[3]) shl 16) or ((s[1] / s[3]) shl 8) or (s[2] / s[3])
            if (picked.none { distance(it, color) < 60 }) picked += color
            if (picked.size == max) break
        }
        return picked
    }

    /** Merges suggestion lists, dropping near-duplicates, keeping order. */
    fun merge(lists: List<List<Int>>, max: Int = 12): List<Int> {
        val out = ArrayList<Int>()
        for (c in lists.flatten()) {
            val opaque = c or (0xFF shl 24)
            if (out.none { distance(it, opaque) < 40 }) out += opaque
            if (out.size == max) break
        }
        return out
    }

    private fun distance(a: Int, b: Int): Int =
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))
}
