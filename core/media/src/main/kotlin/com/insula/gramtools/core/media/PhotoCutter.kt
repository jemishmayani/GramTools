package com.insula.gramtools.core.media

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.WorkerThread
import com.insula.gramtools.core.model.CutMask
import com.insula.gramtools.core.render.ImageDecoding
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Takes a photo's background away, on the phone: each tap finds the whole of what was tapped, with
 * the model in assets/cutout.tflite (Google's MediaPipe "magic touch", Apache License 2.0). Nothing
 * leaves the phone. Everything here is slow, so it's called off the main thread, one call at a time.
 */
@WorkerThread
class PhotoCutter private constructor(private val photo: File, private val sampled: ByteBuffer, private val interpreter: Interpreter) : AutoCloseable {

    /** The whole of what's at ([x], [y]), as fractions of the photo's width and height. */
    fun find(x: Float, y: Float): CutMask {
        // The model takes the photo's colors and, as a fourth channel, where it was tapped.
        val px = x.coerceIn(0f, 1f) * SIZE
        val py = y.coerceIn(0f, 1f) * SIZE
        for (j in 0 until SIZE) for (i in 0 until SIZE) {
            val near = (i + 0.5f - px) * (i + 0.5f - px) + (j + 0.5f - py) * (j + 0.5f - py) <= TAP * TAP
            sampled.putFloat((j * SIZE + i) * CHANNELS * 4 + 12, if (near) 1f else 0f)
        }
        sampled.rewind()
        val out = ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.nativeOrder())
        interpreter.run(sampled, out)
        out.rewind()
        val values = FloatArray(SIZE * SIZE)
        out.asFloatBuffer().get(values)
        return CutMask(SIZE, values)
    }

    /** The photo with only what [mask] keeps, at its full size, into [file] (WebP, see-through). */
    fun save(mask: CutMask, file: File): Boolean {
        val info = ImageDecoding.probe(photo) ?: return false
        val whole = ImageDecoding.decode(photo, ImageDecoding.sampleSize(info.width, info.height, info.width, info.height, ImageDecoding.FULL_MAX_PIXELS)) ?: return false
        val out = cut(whole, mask)
        whole.recycle()
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        return file.outputStream().use { out.compress(format, QUALITY, it) }.also { out.recycle() }
    }

    override fun close() = interpreter.close()

    companion object {
        private const val SIZE = 512
        private const val CHANNELS = 4
        private const val MODEL = "cutout.tflite"
        private const val QUALITY = 92

        /** How big a tap is, in the model's pixels. */
        private const val TAP = 3f

        /** Gets [photo] ready to be cut; null when it can't be read. */
        fun open(context: Context, photo: File): PhotoCutter? {
            val info = ImageDecoding.probe(photo) ?: return null
            val some = ImageDecoding.decode(photo, ImageDecoding.sampleSize(info.width, info.height, SIZE, SIZE, ImageDecoding.PREVIEW_MAX_PIXELS)) ?: return null
            val small = Bitmap.createScaledBitmap(some, SIZE, SIZE, true)
            val pixels = IntArray(SIZE * SIZE)
            small.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
            if (small !== some) small.recycle()
            some.recycle()
            val input = ByteBuffer.allocateDirect(SIZE * SIZE * CHANNELS * 4).order(ByteOrder.nativeOrder())
            for (p in pixels) {
                input.putFloat((p shr 16 and 0xFF) / 255f).putFloat((p shr 8 and 0xFF) / 255f).putFloat((p and 0xFF) / 255f).putFloat(0f)
            }
            val model = context.assets.openFd(MODEL).use { fd -> fd.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) } }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            return PhotoCutter(photo, input, Interpreter(model, Interpreter.Options().setNumThreads(threads)))
        }

        /** [photo] with only what [mask] keeps; the rest is see-through. A new picture. */
        fun cut(photo: Bitmap, mask: CutMask): Bitmap {
            val w = photo.width
            val out = Bitmap.createBitmap(w, photo.height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(w)
            val stays = FloatArray(w)
            for (y in 0 until photo.height) {
                photo.getPixels(pixels, 0, w, 0, y, w, 1)
                mask.row(y, w, photo.height, stays)
                for (x in 0 until w) {
                    val p = pixels[x]
                    pixels[x] = ((p ushr 24) * stays[x] + 0.5f).toInt() shl 24 or (p and 0xFFFFFF)
                }
                out.setPixels(pixels, 0, w, 0, y, w, 1)
            }
            return out
        }
    }
}
