package com.insula.gramtools.core.render

import kotlin.math.min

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

    /** The same for a video's frames, which are blurred one after another: smaller copies, four times as quick. */
    const val VIDEO_WORK_RADIUS = 4f

    /** Pictures with more pixels than this are blurred on all the phone's cores. */
    private const val SHARE_WORK_ABOVE = 128 * 128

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
        // Lines don't depend on each other.
        val all = java.util.stream.IntStream.range(0, lines).let { if (w * h > SHARE_WORK_ABOVE) it.parallel() else it }
        all.forEach { line ->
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
    fun blurred(source: Bitmap, radius: Float, workRadius: Float = MAX_WORK_RADIUS): Blurred {
        val scale = if (radius > workRadius) workRadius / radius else 1f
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

    /** Longest side used for motion and zoom blur work; results are drawn stretched back. */
    private const val EFFECT_WORK_PX = 1024

    /**
     * A [BlurEffect] applied to a whole photo. [pxPerArtboard] converts the effect's artboard
     * pixels into [source] pixels; [crop] says which part is visible, so centers and the
     * tilt-shift band follow the layer, not the full photo. A soft blur wider than [workRadius] works
     * on a smaller copy.
     */
    fun apply(
        frame: Bitmap,
        e: com.insula.gramtools.core.model.BlurEffect,
        pxPerArtboard: Float,
        crop: com.insula.gramtools.core.model.ImageCrop,
        workRadius: Float = MAX_WORK_RADIUS,
    ): Blurred {
        // Video frames during playback live on the graphics chip; blurring needs their pixels here.
        val source = if (frame.config == Bitmap.Config.HARDWARE) frame.copy(Bitmap.Config.ARGB_8888, false) else frame
        val amount = e.amount * pxPerArtboard
        return when (e.type) {
            com.insula.gramtools.core.model.BlurType.SOFT -> blurred(source, amount, workRadius)
            com.insula.gramtools.core.model.BlurType.MOTION -> streak(source, amount) { canvas, t, _, _ ->
                val rad = Math.toRadians(e.angle.toDouble())
                canvas.translate((kotlin.math.cos(rad) * t).toFloat(), (kotlin.math.sin(rad) * t).toFloat())
            }
            com.insula.gramtools.core.model.BlurType.ZOOM -> streak(source, amount) { canvas, t, w, h ->
                val cx = (crop.left + e.center.x * crop.width) * w
                val cy = (crop.top + e.center.y * crop.height) * h
                // t runs −span/2..span/2 in working-copy pixels; copies grow from 1× outward
                // (never shrink, which would leave see-through edges).
                val span = amount * w / source.width
                val k = 1f + (t + span / 2f) / max(w, h)
                canvas.scale(k, k, cx, cy)
            }
            com.insula.gramtools.core.model.BlurType.TILT_SHIFT -> tiltShift(source, amount, e, crop)
        }
    }

    /**
     * Averages copies of the photo moved along a path: [place] positions copy number t
     * (−amount/2..amount/2) on the canvas. A running average keeps every copy equally weighted.
     */
    private inline fun streak(source: Bitmap, amount: Float, place: (android.graphics.Canvas, Float, Int, Int) -> Unit): Blurred {
        if (amount < 1f) return Blurred(source, 1f)
        val scale = min(1f, EFFECT_WORK_PX.toFloat() / max(source.width, source.height))
        val w = max(1, (source.width * scale).roundToInt())
        val h = max(1, (source.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        val span = amount * scale
        val steps = (span / 2f).roundToInt().coerceIn(4, 24)
        for (i in 0 until steps) {
            val t = (i.toFloat() / (steps - 1) - 0.5f) * span
            paint.alpha = (255f / (i + 1)).roundToInt().coerceIn(1, 255)
            val count = canvas.save()
            place(canvas, t, w, h)
            canvas.drawBitmap(small, 0f, 0f, paint)
            canvas.restoreToCount(count)
        }
        return Blurred(out, w.toFloat() / source.width)
    }

    /** Sharp band across the photo, blur fading in above and below it (a "miniature" look). */
    private fun tiltShift(source: Bitmap, amount: Float, e: com.insula.gramtools.core.model.BlurEffect, crop: com.insula.gramtools.core.model.ImageCrop): Blurred {
        val soft = blurred(source, amount)
        val scale = soft.scale
        val w = soft.bitmap.width
        val h = soft.bitmap.height
        val out = soft.bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(out)
        val sharp = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source
        // The sharp band runs through the center along [angle] (0° = horizontal), fading out on both sides.
        val cx = (crop.left + e.center.x * crop.width) * w
        val mid = (crop.top + e.center.y * crop.height) * h
        val half = e.focusSize * crop.height * h / 2f
        val feather = max(1f, half)
        val rad = Math.toRadians(e.angle.toDouble())
        val nx = (-kotlin.math.sin(rad)).toFloat() // across the band
        val ny = kotlin.math.cos(rad).toFloat()
        val layer = canvas.saveLayer(null, null)
        canvas.drawBitmap(sharp, 0f, 0f, null)
        val mask = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(
                cx - nx * (half + feather), mid - ny * (half + feather), cx + nx * (half + feather), mid + ny * (half + feather),
                intArrayOf(0x00000000, 0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
                floatArrayOf(0f, feather / (2 * (half + feather)), 1f - feather / (2 * (half + feather)), 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask)
        canvas.restoreToCount(layer)
        return Blurred(out, scale)
    }
}
