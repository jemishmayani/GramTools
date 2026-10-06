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

    /** Share of the second slide shown beside the first in a carousel's thumbnail. */
    const val CAROUSEL_PEEK = 0.22f

    /**
     * Renders the first slide at [widthPx] wide. Carousels also show the start of slide 2 at the
     * right edge (a swipe hint), so their thumbnail is [CAROUSEL_PEEK] wider.
     */
    fun render(
        project: Project,
        renderer: DocumentRenderer = DocumentRenderer(),
        widthPx: Int = WIDTH_PX,
        images: ImageSource? = null,
    ): Bitmap {
        renderer.images = images
        val first = project.slideRect(0)
        val region = if (project.slides.size > 1) {
            com.insula.gramtools.core.model.Rect(first.left, first.top, first.right + first.width * CAROUSEL_PEEK, first.bottom)
        } else first
        val scale = widthPx / first.width
        val outWidth = (region.width * scale).roundToInt().coerceAtLeast(1)
        val heightPx = (region.height * scale).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outWidth, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        renderer.render(canvas, project, region, timeMs = 0, quality = RenderQuality.PREVIEW, pixelScale = scale)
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
