package com.insula.gramtools.core.render

import android.graphics.ColorMatrix
import android.graphics.Path
import android.graphics.RectF
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.MaskGeometry
import com.insula.gramtools.core.model.MaskShape
import kotlin.math.min

/** Outline of a mask in a layer's local box. Matches the hit testing in core:editing. */
fun maskPath(mask: MaskShape, w: Float, h: Float, cornerRadius: Float, into: Path = Path()): Path {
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
        MaskShape.HEXAGON -> {
            val pts = MaskGeometry.hexagon(w, h)
            into.moveTo(pts[0].x, pts[0].y)
            pts.drop(1).forEach { into.lineTo(it.x, it.y) }
            into.close()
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
