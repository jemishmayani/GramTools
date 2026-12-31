package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.stillAt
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

    /** How far each page behind the cover is offset (right and down), as a share of the slide width. */
    const val CAROUSEL_STEP = 0.045f

    /** Size of each page in a carousel's stack, as a share of the thumbnail. */
    const val CAROUSEL_PAGE = 0.86f

    /**
     * Renders the first slide at [widthPx] wide, in the slide's own proportions. Carousels look like
     * a little stack of pages inside that same frame: the cover in front, slides 2 and 3 behind it,
     * each offset down and to the right, with soft shadows. Around the stack is see-through.
     * A design with a length is shown as it is at its cover: only what's on screen then.
     */
    fun render(
        design: Project,
        renderer: DocumentRenderer = DocumentRenderer(),
        widthPx: Int = WIDTH_PX,
        images: ImageSource? = null,
    ): Bitmap {
        val project = design.stillAt(design.coverMs)
        renderer.images = images
        val first = project.slideRect(0)
        val scale = widthPx / first.width
        val w = first.width * scale
        val h = first.height * scale
        val bitmap = Bitmap.createBitmap(widthPx.coerceAtLeast(1), h.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val behind = minOf(project.slides.size - 1, 2) // pages behind the cover
        if (behind == 0) {
            canvas.scale(scale, scale)
            renderer.render(canvas, project, first, timeMs = project.coverMs, quality = RenderQuality.PREVIEW, pixelScale = scale)
            return bitmap
        }
        val page = coverRect(w, h, project.slides.size)
        val step = w * CAROUSEL_STEP
        val pw = page.width()
        val ph = page.height()
        val k = pw / w
        val radius = w * 0.035f
        val shade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF000000.toInt()
            setShadowLayer(w * 0.022f, w * 0.004f, w * 0.008f, 0x40000000)
        }
        val clip = android.graphics.Path()
        // Back to front: slide 3, slide 2, then the cover.
        for (i in behind downTo 0) {
            val count = canvas.save()
            canvas.translate(page.left + step * i, page.top + step * i)
            canvas.drawRoundRect(0f, 0f, pw, ph, radius, radius, shade)
            clip.reset()
            clip.addRoundRect(0f, 0f, pw, ph, radius, radius, android.graphics.Path.Direction.CW)
            canvas.clipPath(clip)
            canvas.scale(scale * k, scale * k)
            renderer.render(canvas, project, project.slideRect(i), timeMs = project.coverMs, quality = RenderQuality.PREVIEW, pixelScale = scale * k)
            canvas.restoreToCount(count)
        }
        return bitmap
    }

    /**
     * Where the cover page sits in a carousel thumbnail [w] × [h] (pixels or any unit): the stack
     * of up to three pages is centered in the frame.
     */
    fun coverRect(w: Float, h: Float, slides: Int): android.graphics.RectF {
        val behind = (slides - 1).coerceIn(0, 2)
        if (behind == 0) return android.graphics.RectF(0f, 0f, w, h)
        val pw = w * CAROUSEL_PAGE
        val ph = h * CAROUSEL_PAGE
        val spread = w * CAROUSEL_STEP * behind
        val left = (w - pw - spread) / 2f
        val top = (h - ph - spread) / 2f
        return android.graphics.RectF(left, top, left + pw, top + ph)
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
