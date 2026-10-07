package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import com.insula.gramtools.core.model.Project
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.math.roundToInt

/** Small previews for the home screen, drawn by the same renderer as everything else. */
object Thumbnails {
    const val WIDTH_PX = 360
    private const val WEBP_QUALITY = 85

    /** How far each card behind the cover sticks out on the right, as a share of the slide width. */
    const val CAROUSEL_STEP = 0.08f

    /**
     * Renders the first slide at [widthPx] wide. Carousels look like a small stack of cards: the
     * cover in front, slides 2 and 3 behind it, each a little smaller and sticking out to the right
     * (so the thumbnail is 2 × [CAROUSEL_STEP] wider). The space around the back cards is see-through.
     */
    fun render(
        project: Project,
        renderer: DocumentRenderer = DocumentRenderer(),
        widthPx: Int = WIDTH_PX,
        images: ImageSource? = null,
    ): Bitmap {
        renderer.images = images
        val first = project.slideRect(0)
        val scale = widthPx / first.width
        val w = first.width * scale
        val h = first.height * scale
        val behind = minOf(project.slides.size - 1, 2) // cards behind the cover
        val outWidth = (w * (1f + CAROUSEL_STEP * behind)).roundToInt().coerceAtLeast(1)
        val heightPx = h.roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outWidth, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (behind == 0) {
            canvas.scale(scale, scale)
            renderer.render(canvas, project, first, timeMs = 0, quality = RenderQuality.PREVIEW, pixelScale = scale)
            return bitmap
        }
        val radius = w * 0.04f
        val shade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x00000000
            setShadowLayer(w * 0.025f, -w * 0.006f, 0f, 0x55000000)
        }
        val clip = android.graphics.Path()
        // Back to front: slide 3, slide 2, then the cover over them.
        for (i in behind downTo 0) {
            val k = 1f - 0.08f * i // each card further back is a little smaller
            val cw = w * k
            val ch = h * k
            val right = w * (1f + CAROUSEL_STEP * i)
            val left = right - cw
            val top = (h - ch) / 2f
            val count = canvas.save()
            canvas.translate(left, top)
            // A soft shadow on the left edge of the cards in front of others, so the layers read apart.
            if (i < behind) canvas.drawRoundRect(0f, 0f, cw, ch, radius, radius, shade.apply { color = 0xFF000000.toInt() })
            clip.reset()
            clip.addRoundRect(0f, 0f, cw, ch, radius, radius, android.graphics.Path.Direction.CW)
            canvas.clipPath(clip)
            canvas.scale(scale * k, scale * k)
            renderer.render(canvas, project, project.slideRect(i), timeMs = 0, quality = RenderQuality.PREVIEW, pixelScale = scale * k)
            // Cards further back are slightly dimmed, so the cover stands out.
            if (i > 0) canvas.drawColor(((0.12f * i * 255).roundToInt() shl 24))
            canvas.restoreToCount(count)
        }
        return bitmap
    }

    /** Writes [bitmap] as WebP, replacing [target] only once the new file is complete. */
    @Throws(IOException::class)
    fun write(bitmap: Bitmap, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            if (!bitmap.compress(webpFormat(), WEBP_QUALITY, out)) throw IOException("Could not encode thumbnail")
            out.flush()
            out.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
}
