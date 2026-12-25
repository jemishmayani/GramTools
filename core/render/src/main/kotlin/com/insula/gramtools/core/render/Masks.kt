package com.insula.gramtools.core.render

import android.graphics.ColorMatrix
import android.graphics.Path
import android.graphics.RectF
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.MaskGeometry
import com.insula.gramtools.core.model.MaskShape
import kotlin.math.min

/** Outline of a mask in a layer's local box. Matches the hit testing in core:editing. */
fun maskPath(
    mask: MaskShape,
    w: Float,
    h: Float,
    cornerRadius: Float,
    into: Path = Path(),
    sides: Int = 5,
    inner: Float = 0.45f,
    /** Draw the shape at 1:1: the largest square inside w × h, centered. */
    square: Boolean = false,
): Path {
    if (square && w != h) {
        val side = min(w, h)
        maskPath(mask, side, side, cornerRadius, into, sides, inner, square = false)
        into.offset((w - side) / 2f, (h - side) / 2f)
        return into
    }
    into.reset()
    when (mask) {
        MaskShape.RECT -> {
            val r = min(cornerRadius, min(w, h) / 2f)
            if (r > 0f) into.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW) else into.addRect(0f, 0f, w, h, Path.Direction.CW)
        }
        MaskShape.ELLIPSE -> into.addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
        MaskShape.ARCH -> {
            val r = MaskGeometry.archRadius(w, h)
            into.moveTo(0f, h)
            into.lineTo(0f, r)
            into.arcTo(RectF(w / 2f - r, 0f, w / 2f + r, 2 * r), 180f, 180f, false)
            into.lineTo(w, r)
            into.lineTo(w, h)
            into.close()
        }
        MaskShape.HEXAGON -> into.addPoints(MaskGeometry.hexagon(w, h))
        MaskShape.POLYGON -> into.addPoints(MaskGeometry.polygon(w, h, sides))
        MaskShape.STAR -> into.addPoints(MaskGeometry.star(w, h, sides, inner))
        MaskShape.HEART -> {
            fun x(f: Float) = f * w
            fun y(f: Float) = f * h
            into.moveTo(x(0.5f), y(0.28f))
            into.cubicTo(x(0.5f), y(0.1f), x(0.3f), y(0f), x(0.17f), y(0f))
            into.cubicTo(x(0.05f), y(0f), x(0f), y(0.12f), x(0f), y(0.27f))
            into.cubicTo(x(0f), y(0.55f), x(0.3f), y(0.72f), x(0.5f), y(1f))
            into.cubicTo(x(0.7f), y(0.72f), x(1f), y(0.55f), x(1f), y(0.27f))
            into.cubicTo(x(1f), y(0.12f), x(0.95f), y(0f), x(0.83f), y(0f))
            into.cubicTo(x(0.7f), y(0f), x(0.5f), y(0.1f), x(0.5f), y(0.28f))
            into.close()
        }
        MaskShape.SPEECH -> {
            // A rounded bubble with a tail at the lower left, merged into one outline.
            val body = h * 0.8f
            val r = min(maxOf(cornerRadius, min(w, body) * 0.18f), min(w, body) / 2f)
            val bubble = Path().apply { addRoundRect(RectF(0f, 0f, w, body), r, r, Path.Direction.CW) }
            // The tail's base sits just above where the bottom corners start curving, where the body
            // is full width, so it stays joined however round the corners are.
            val baseY = body - r
            val tail = Path().apply {
                moveTo(w * 0.18f, baseY)
                lineTo(w * 0.14f, h)
                lineTo(w * 0.38f, baseY)
                close()
            }
            bubble.op(tail, Path.Op.UNION)
            into.addPath(bubble)
        }
    }
    return into
}

/**
 * Brightness, contrast, saturation and warmth as one color matrix, so adjustments cost almost
 * nothing per frame. Blur is handled separately.
 */
fun colorMatrixFor(a: Adjustments): ColorMatrix {
    val m = ColorMatrix().apply { setSaturation(1f + a.saturation) }
    val c = 1f + a.contrast
    val t = 128f * (1f - c) + a.brightness * 96f
    m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
    val warm = a.warmth * 24f
    m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, warm, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, -warm, 0f, 0f, 0f, 1f, 0f)))
    return m
}

/** A [filter]'s colors, then the adjustments [a] on top. */
fun colorMatrixFor(filter: com.insula.gramtools.core.model.PhotoFilter?, a: Adjustments): ColorMatrix {
    val m = filter?.matrix?.let(::ColorMatrix) ?: return colorMatrixFor(a)
    if (!a.isNeutralColor) m.postConcat(colorMatrixFor(a))
    return m
}

private fun Path.addPoints(points: List<com.insula.gramtools.core.model.Vec2>) {
    moveTo(points[0].x, points[0].y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
    close()
}
