package com.insula.gramtools.core.render

import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.Rect
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.ImageFit
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.valueAt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import com.insula.gramtools.core.model.Rect as ArtRect

enum class RenderQuality {
    /** On-screen editing. May use downsampled images (from Phase 2). */
    PREVIEW,

    /** Files the user exports. Always full resolution. */
    EXPORT,
}

/**
 * The single renderer used everywhere: editor preview, thumbnails, image export and,
 * from Phase 7, video frames. What the user sees is exactly what they export.
 *
 * It draws in artboard pixels with [region]'s top-left at the canvas origin; the caller
 * applies any zoom by scaling the canvas first. Editor overlays (selection, grids, guides)
 * are never drawn here.
 *
 * Not thread-safe (it reuses paint objects): use one instance per thread.
 */
class DocumentRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val maskPath = Path()
    private val src = Rect()
    private var colorFilterKey: Adjustments? = null
    private var colorFilter: ColorMatrixColorFilter? = null
    private var project: Project? = null
    private var pixelScale = 1f

    /** Where photos come from. Without one, image layers draw as neutral placeholders. */
    var images: ImageSource? = null

    fun render(
        canvas: Canvas,
        project: Project,
        region: ArtRect,
        timeMs: Long = 0,
        quality: RenderQuality = RenderQuality.PREVIEW,
        /** Output pixels per artboard pixel (editor zoom, thumbnail scale); photos decode to match. */
        pixelScale: Float = 1f,
    ) {
        this.project = project
        this.pixelScale = if (quality == RenderQuality.EXPORT) maxOf(pixelScale, 1f) else pixelScale
        val count = canvas.save()
        canvas.translate(-region.left, -region.top)
        canvas.clipRect(region.left, region.top, region.right, region.bottom)

        bounds.set(0f, 0f, project.artboardWidth.toFloat(), project.artboardHeight.toFloat())
        val bg = project.background
        if (bg is Fill.ImageFill) drawImageBackground(canvas, bg, bounds)
        else if (configurePaint(bg, bounds, opacity = 1f)) canvas.drawRect(bounds, paint)

        for (node in project.layers) drawNode(canvas, node, timeMs, 1f)
        canvas.restoreToCount(count)
    }

    /** Draws a node in its parent's coordinate space. Group children are relative to the group's top-left. */
    private fun drawNode(canvas: Canvas, node: Node, timeMs: Long, parentScale: Float) {
        if (node.hidden) return
        val opacity = node.opacity.valueAt(timeMs).coerceIn(0f, 1f)
        if (opacity <= 0f) return

        val t = node.transform
        val position = t.position.valueAt(timeMs)
        val scale = t.scale.valueAt(timeMs)
        val rotation = t.rotation.valueAt(timeMs)
        val w = node.size.width
        val h = node.size.height

        val count = canvas.save()
        canvas.translate(position.x, position.y)
        canvas.rotate(rotation)
        canvas.scale(scale.x, scale.y)
        canvas.translate(-t.pivot.x * w, -t.pivot.y * h)

        when (node) {
            is ShapeNode -> drawShape(canvas, node, opacity)
            is ImageNode -> drawImage(canvas, node, opacity, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            is GroupNode -> {
                // A group's opacity applies to its children as one image.
                if (opacity < 1f) canvas.saveLayerAlpha(null, (opacity * 255).roundToInt())
                for (child in node.children) drawNode(canvas, child, timeMs, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            }
        }
        canvas.restoreToCount(count)
    }

    private fun drawImage(canvas: Canvas, node: ImageNode, opacity: Float, scale: Float) {
        val w = node.size.width
        val h = node.size.height
        val count = canvas.save()
        canvas.clipPath(maskPath(node.mask, w, h, node.cornerRadius, maskPath))
        val asset = project?.assets?.get(node.assetId)
        val px = pixelScale * scale
        val bitmap = asset?.let {
            images?.bitmap(it, (w * px / node.crop.width).toInt(), (h * px / node.crop.height).toInt())
        }
        if (bitmap == null) {
            paint.reset()
            paint.color = PLACEHOLDER
            paint.alpha = (opacity * 255).roundToInt()
            canvas.drawRect(0f, 0f, w, h, paint)
        } else {
            if (node.flipX || node.flipY) canvas.scale(if (node.flipX) -1f else 1f, if (node.flipY) -1f else 1f, w / 2f, h / 2f)
            src.set(
                (node.crop.left * bitmap.width).roundToInt(), (node.crop.top * bitmap.height).roundToInt(),
                (node.crop.right * bitmap.width).roundToInt(), (node.crop.bottom * bitmap.height).roundToInt(),
            )
            bounds.set(0f, 0f, w, h)
            paint.reset()
            paint.isFilterBitmap = true
            paint.isAntiAlias = true
            paint.alpha = (opacity * 255).roundToInt()
            paint.colorFilter = filterFor(node.adjust)
            canvas.drawBitmap(bitmap, src, bounds, paint)
        }
        canvas.restoreToCount(count)
    }

    private fun filterFor(a: Adjustments): ColorMatrixColorFilter? {
        if (a.isNeutralColor) return null
        if (a != colorFilterKey) {
            colorFilterKey = a
            colorFilter = ColorMatrixColorFilter(colorMatrixFor(a))
        }
        return colorFilter
    }

    /** A photo filling the artboard: cover (crop to fill), contain (fit inside) or stretch. */
    private fun drawImageBackground(canvas: Canvas, fill: Fill.ImageFill, area: RectF) {
        val asset = project?.assets?.get(fill.assetId)
        val bitmap = asset?.let { images?.bitmap(it, (area.width() * pixelScale).toInt(), (area.height() * pixelScale).toInt()) }
        if (bitmap == null) {
            paint.reset()
            paint.color = PLACEHOLDER
            canvas.drawRect(area, paint)
            return
        }
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val dst = RectF(area)
        src.set(0, 0, bitmap.width, bitmap.height)
        when (fill.fit) {
            ImageFit.COVER -> {
                val k = maxOf(area.width() / bw, area.height() / bh)
                val sw = area.width() / k
                val sh = area.height() / k
                src.set(((bw - sw) / 2f).roundToInt(), ((bh - sh) / 2f).roundToInt(), ((bw + sw) / 2f).roundToInt(), ((bh + sh) / 2f).roundToInt())
            }
            ImageFit.CONTAIN -> {
                val k = minOf(area.width() / bw, area.height() / bh)
                val dw = bw * k
                val dh = bh * k
                dst.set(area.centerX() - dw / 2f, area.centerY() - dh / 2f, area.centerX() + dw / 2f, area.centerY() + dh / 2f)
            }
            ImageFit.STRETCH -> Unit
        }
        paint.reset()
        paint.isFilterBitmap = true
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    private fun drawShape(canvas: Canvas, node: ShapeNode, opacity: Float) {
        bounds.set(0f, 0f, node.size.width, node.size.height)
        if (!configurePaint(node.fill, bounds, opacity)) return
        when (node.shape) {
            ShapeType.RECT ->
                if (node.cornerRadius > 0f) {
                    canvas.drawRoundRect(bounds, node.cornerRadius, node.cornerRadius, paint)
                } else {
                    canvas.drawRect(bounds, paint)
                }
            ShapeType.ELLIPSE -> canvas.drawOval(bounds, paint)
        }
    }

    /** Sets up [paint] to paint [fill] over [area]. Returns false if there is nothing to draw. */
    private fun configurePaint(fill: Fill, area: RectF, opacity: Float): Boolean {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        when (fill) {
            is Fill.Solid -> {
                paint.color = fill.color.argb
                paint.alpha = (android.graphics.Color.alpha(fill.color.argb) * opacity).roundToInt()
                return true
            }
            is Fill.LinearGradient -> {
                val rad = Math.toRadians(fill.angleDegrees.toDouble())
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                // Half-length so the gradient spans the area's full extent along its direction.
                val half = abs(area.width() / 2f * dx) + abs(area.height() / 2f * dy)
                val cx = area.centerX()
                val cy = area.centerY()
                paint.shader = LinearGradient(
                    cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                    fill.stops.map { it.color.argb }.toIntArray(),
                    fill.stops.map { it.offset }.toFloatArray(),
                    Shader.TileMode.CLAMP,
                )
            }
            is Fill.RadialGradient -> {
                paint.shader = RadialGradient(
                    area.left + fill.center.x * area.width(),
                    area.top + fill.center.y * area.height(),
                    fill.radius * max(area.width(), area.height()),
                    fill.stops.map { it.color.argb }.toIntArray(),
                    fill.stops.map { it.offset }.toFloatArray(),
                    Shader.TileMode.CLAMP,
                )
            }
            is Fill.ImageFill -> return false // Image fills are rendered from Phase 2.
        }
        paint.alpha = (opacity * 255).roundToInt()
        return true
    }

    private companion object {
        /** Neutral gray shown while a photo loads or if it's missing. */
        const val PLACEHOLDER = 0xFFD9DADF.toInt()
    }
}
