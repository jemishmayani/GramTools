package com.insula.gramtools.core.export

import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * How a clip's YUV numbers become colours: which standard it was filmed in, whether black is 16 or 0,
 * and the [hdr] it still has, if any.
 */
internal class YuvColours private constructor(kr: Float, kb: Float, full: Boolean, val hdr: HdrCurve?) {
    val yOffset = if (full) 0f else 16f
    val y = if (full) 1f else 255f / 219f
    private val c = if (full) 1f else 255f / 224f
    private val kg = 1f - kr - kb
    val rv = 2f * (1f - kr) * c
    val bu = 2f * (1f - kb) * c
    val gu = 2f * kb * (1f - kb) / kg * c
    val gv = 2f * kr * (1f - kr) / kg * c

    companion object {
        // MediaFormat's numbers for COLOR_STANDARD_* and COLOR_RANGE_FULL.
        private const val BT709 = 1
        private const val BT601_PAL = 2
        private const val BT601_NTSC = 4
        private const val BT2020 = 6
        private const val RANGE_FULL = 1

        /** From the decoder's own words; a clip that doesn't say is HD video's BT.709, or BT.601 when smaller, as players assume. HDR is BT.2020. */
        fun of(standard: Int?, range: Int?, width: Int, height: Int, hdr: HdrCurve? = null): YuvColours {
            val full = range == RANGE_FULL
            val known = standard?.takeIf { it == BT709 || it == BT601_PAL || it == BT601_NTSC || it == BT2020 }
                ?: if (hdr != null) BT2020 else if (min(width, height) >= 720) BT709 else BT601_NTSC
            return when (known) {
                BT709 -> YuvColours(0.2126f, 0.0722f, full, hdr)
                BT2020 -> YuvColours(0.2627f, 0.0593f, full, hdr)
                else -> YuvColours(0.299f, 0.114f, full, hdr)
            }
        }
    }
}

/**
 * One plane of a decoded picture: [width] × [height] samples starting at [left], [top] in [buffer].
 * [high] is where a sample's top eight bits are (1 for 10-bit pictures, which use two bytes).
 */
internal class YuvPlane(
    val buffer: ByteBuffer, val rowStride: Int, val pixelStride: Int, val high: Int,
    val left: Int, val top: Int, val width: Int, val height: Int,
)

/**
 * Turns decoded YUV pictures into upright colour pixels at the size they're drawn. Making a picture
 * smaller averages every pixel that falls in each new one (picking single pixels made fine detail
 * shimmer); the colour planes, which are half the size, are blended when they have to grow.
 * Keeps its working memory between frames: use one per clip, on one thread.
 */
internal class YuvScale(private val outW: Int, private val outH: Int, private val rotation: Int, private val colours: YuvColours) {
    private val pixels = IntArray(outW * outH)
    private val sideways = rotation % 180 != 0
    /** The size before turning the picture upright. */
    private val w = if (sideways) outH else outW
    private val h = if (sideways) outW else outH
    private var planes: List<Shrink>? = null
    private val toSdr = colours.hdr?.let { HdrToSdr(it) }

    /** The picture's pixels (ARGB, row by row); the same array each time. */
    fun convert(y: YuvPlane, u: YuvPlane, v: YuvPlane): IntArray {
        val (py, pu, pv) = planes?.takeIf { it[0].fits(y) && it[1].fits(u) && it[2].fits(v) }
            ?: listOf(y, u, v).map { Shrink(it.width, it.height, w, h) }.also { planes = it }
        py.start(y)
        pu.start(u)
        pv.start(v)
        val k = colours
        for (row in 0 until h) {
            val ys = py.row(row)
            val us = pu.row(row)
            val vs = pv.row(row)
            // Where this row's first pixel lands in the upright picture, and the step to its next one.
            var at: Int
            val step: Int
            when (rotation) {
                90 -> { at = outW - 1 - row; step = outW }
                180 -> { at = (outH - 1 - row) * outW + outW - 1; step = -1 }
                270 -> { at = (outH - 1) * outW + row; step = -outW }
                else -> { at = row * outW; step = 1 }
            }
            if (toSdr != null) {
                for (x in 0 until w) {
                    val l = (ys[x] - k.yOffset) * k.y
                    val cu = us[x] - 128f
                    val cv = vs[x] - 128f
                    pixels[at] = toSdr.argb((l + k.rv * cv) / 255f, (l - k.gu * cu - k.gv * cv) / 255f, (l + k.bu * cu) / 255f)
                    at += step
                }
                continue
            }
            for (x in 0 until w) {
                val l = (ys[x] - k.yOffset) * k.y + 0.5f
                val cu = us[x] - 128f
                val cv = vs[x] - 128f
                val r = clamp((l + k.rv * cv).toInt())
                val g = clamp((l - k.gu * cu - k.gv * cv).toInt())
                val b = clamp((l + k.bu * cu).toInt())
                pixels[at] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                at += step
            }
        }
        return pixels
    }

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

    /** Which source samples make each new one, and how much each counts. */
    private class Taps(src: Int, out: Int) {
        val size: Int
        val start = IntArray(out)
        val count = IntArray(out)
        val weight: FloatArray

        init {
            val s = src.toFloat() / out
            if (s <= 1f) {
                size = min(2, src)
                weight = FloatArray(out * size)
                for (o in 0 until out) {
                    val pos = (o + 0.5f) * s - 0.5f
                    start[o] = floor(pos).toInt().coerceIn(0, max(src - 2, 0))
                    count[o] = size
                    val f = (pos - start[o]).coerceIn(0f, 1f)
                    if (size == 1) weight[o] = 1f else {
                        weight[o * 2] = 1f - f
                        weight[o * 2 + 1] = f
                    }
                }
            } else {
                size = ceil(s).toInt() + 1
                weight = FloatArray(out * size)
                for (o in 0 until out) {
                    val a = o * s
                    val b = a + s
                    start[o] = a.toInt().coerceAtMost(src - 1)
                    count[o] = min(size, src - start[o])
                    var sum = 0f
                    for (t in 0 until count[o]) {
                        val i = start[o] + t
                        val part = (min(b, i + 1f) - max(a, i.toFloat())).coerceAtLeast(0f)
                        weight[o * size + t] = part
                        sum += part
                    }
                    for (t in 0 until count[o]) weight[o * size + t] /= sum
                }
            }
        }
    }

    /** One plane resized row by row: rows are read once and kept only while they're needed. */
    private class Shrink(private val srcW: Int, private val srcH: Int, private val outW: Int, outH: Int) {
        private val across = Taps(srcW, outW)
        private val down = Taps(srcH, outH)
        private val kept = Array(down.size + 1) { FloatArray(outW) }
        private val keptRow = IntArray(kept.size)
        private val out = FloatArray(outW)
        private var raw = ByteArray(0)
        private lateinit var plane: YuvPlane
        private lateinit var from: ByteBuffer

        fun fits(p: YuvPlane) = p.width == srcW && p.height == srcH

        fun start(p: YuvPlane) {
            plane = p
            from = p.buffer.duplicate()
            keptRow.fill(-1)
            val bytes = (srcW - 1) * p.pixelStride + p.high + 1
            if (raw.size != bytes) raw = ByteArray(bytes)
        }

        private fun across(y: Int): FloatArray {
            val slot = y % kept.size
            val to = kept[slot]
            if (keptRow[slot] == y) return to
            keptRow[slot] = y
            from.position((plane.top + y) * plane.rowStride + plane.left * plane.pixelStride)
            from.get(raw, 0, raw.size)
            val step = plane.pixelStride
            val size = across.size
            val weight = across.weight
            if (plane.high == 1) {
                // With the two bits below the top eight: dark HDR skies show bands without them.
                for (o in 0 until outW) {
                    var i = across.start[o] * step
                    var w = o * size
                    var sum = 0f
                    repeat(across.count[o]) {
                        sum += ((raw[i + 1].toInt() and 0xFF) + (raw[i].toInt() and 0xFF) / 256f) * weight[w++]
                        i += step
                    }
                    to[o] = sum
                }
                return to
            }
            for (o in 0 until outW) {
                var i = across.start[o] * step
                var w = o * size
                var sum = 0f
                repeat(across.count[o]) {
                    sum += (raw[i].toInt() and 0xFF) * weight[w++]
                    i += step
                }
                to[o] = sum
            }
            return to
        }

        fun row(o: Int): FloatArray {
            out.fill(0f)
            for (t in 0 until down.count[o]) {
                val k = down.weight[o * down.size + t]
                if (k == 0f) continue
                val r = across(down.start[o] + t)
                for (x in 0 until outW) out[x] += r[x] * k
            }
            return out
        }
    }
}
