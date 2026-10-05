package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File

/** Reads photo sizes and decodes photos upright, no larger than needed. */
object ImageDecoding {

    /** Upright pixel size and the EXIF orientation that makes it upright. */
    data class Info(val width: Int, val height: Int, val orientation: Int)

    fun probe(file: File): Info? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val orientation = orientation(file)
        return if (swapsAxes(orientation)) Info(opts.outHeight, opts.outWidth, orientation) else Info(opts.outWidth, opts.outHeight, orientation)
    }

    fun orientation(file: File): Int = runCatching {
        ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun swapsAxes(o: Int) = o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270 ||
        o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_TRANSVERSE

    /** Editor previews never exceed about 4 megapixels (2048 × 2048), whatever the photo's size. */
    const val PREVIEW_MAX_PIXELS = 2048L * 2048L

    /** Thumbnails and export never exceed about 16.8 megapixels (4096 × 4096). */
    const val FULL_MAX_PIXELS = 4096L * 4096L

    /**
     * Largest power-of-two reduction that still leaves the upright image at least
     * [minWidth] × [minHeight], then reduced further until it has at most [maxPixels].
     * The cap keeps a 50-megapixel photo from ever being decoded at full size for a preview.
     * 1 means full size.
     */
    fun sampleSize(width: Int, height: Int, minWidth: Int, minHeight: Int, maxPixels: Long = Long.MAX_VALUE): Int {
        var sample = 1
        while (width / (sample * 2) >= minWidth.coerceAtLeast(1) && height / (sample * 2) >= minHeight.coerceAtLeast(1)) sample *= 2
        while ((width / sample).toLong() * (height / sample) > maxPixels && sample < 1024) sample *= 2
        return sample
    }

    /** Decodes upright at [sample] reduction. Null if the file can't be read. */
    fun decode(file: File, sample: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.path, opts) ?: return null
        val m = orientationMatrix(orientation(file)) ?: return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }

    private fun orientationMatrix(o: Int): Matrix? = when (o) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(270f); postScale(-1f, 1f) }
        else -> null
    }
}
