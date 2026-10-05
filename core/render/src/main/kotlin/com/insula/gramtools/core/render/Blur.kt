package com.insula.gramtools.core.render

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Soft blur computed by GramTools itself (three box-blur passes ≈ Gaussian), so preview and
 * export look identical on every Android version.
 */
object Blur {
    /** Largest radius actually blurred; bigger blurs work on a downscaled copy. */
    private const val MAX_WORK_RADIUS = 8f

    /** Blurs ARGB [pixels] in place, [radius] in pixels. */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
        if (radius <= 0 || width <= 0 || height <= 0) return
        val tmp = IntArray(pixels.size)
        repeat(3) {
            pass(pixels, tmp, width, height, radius, horizontal = true)
            pass(tmp, pixels, width, height, radius, horizontal = false)
        }
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var a = 0; var rr = 0; var g = 0; var b = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                a += p ushr 24; rr += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = (a / window shl 24) or (rr / window shl 16) or (g / window shl 8) or (b / window)
                val out = src[idx(i - r)]
                val inp = src[idx(i + r + 1)]
                a += (inp ushr 24) - (out ushr 24)
                rr += (inp shr 16 and 0xFF) - (out shr 16 and 0xFF)
                g += (inp shr 8 and 0xFF) - (out shr 8 and 0xFF)
                b += (inp and 0xFF) - (out and 0xFF)
            }
        }
    }

    /**
     * A blurred copy of [source], [radius] in [source] pixels. The copy may be smaller than the
     * source (by [Blurred.scale]); draw it stretched back to the original size.
     */
    fun blurred(source: Bitmap, radius: Float): Blurred {
        val scale = if (radius > MAX_WORK_RADIUS) MAX_WORK_RADIUS / radius else 1f
        val w = max(1, (source.width * scale).roundToInt())
        val h = max(1, (source.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        boxBlur(pixels, w, h, ceil(radius * scale / 1.7f).toInt()) // 3 box passes ≈ Gaussian of this radius
        val out = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return Blurred(out, w.toFloat() / source.width)
    }

    data class Blurred(val bitmap: Bitmap, val scale: Float)
}
