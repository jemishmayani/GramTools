package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.RenderQuality
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws slides as finished photos: full size, exactly as the editor shows them, with nothing editor-only. */
object PhotoExport {
    /** The longest side of an exported photo; custom sizes beyond it are scaled down. */
    const val MAX_SIDE = 4096
    private const val JPEG_QUALITY = 95

    /** Pixel size of slide photos of [project]: the slide's own size, within [MAX_SIDE]. */
    fun pixelSize(project: Project): Pair<Int, Int> {
        val w = project.slideSize.width.toFloat()
        val h = project.slideSize.height.toFloat()
        val k = min(1f, MAX_SIDE / max(w, h))
        return (w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1)
    }

    /**
     * Slide [slide] of [project] at [timeMs] (animations played to that moment). A JPEG has no
     * transparency, so anything see-through lands on white rather than black.
     */
    fun render(project: Project, slide: Int, renderer: DocumentRenderer, timeMs: Long, format: PhotoFormat): Bitmap {
        val (pw, ph) = pixelSize(project)
        val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        if (format == PhotoFormat.JPEG) bmp.eraseColor(Color.WHITE)
        val k = pw / project.slideSize.width.toFloat()
        val canvas = Canvas(bmp)
        canvas.scale(k, k)
        renderer.render(
            canvas, project, project.slideRect(slide),
            timeMs = timeMs, quality = RenderQuality.EXPORT, pixelScale = k,
            animate = project.timeline.durationMs > 0L,
        )
        return bmp
    }

    /** Writes [bitmap] as [format]. */
    fun write(bitmap: Bitmap, format: PhotoFormat, out: OutputStream) {
        val ok = when (format) {
            PhotoFormat.JPEG -> bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            PhotoFormat.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (!ok) throw java.io.IOException("Couldn't write the photo")
    }
}
