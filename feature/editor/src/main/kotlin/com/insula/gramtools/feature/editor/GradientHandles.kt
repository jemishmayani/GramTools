package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.TextEdits
import com.insula.gramtools.core.editing.TextHeight
import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Whose gradient the on-canvas handles edit. */
sealed interface GradientTarget {
    data class ShapeFill(val id: String) : GradientTarget
    data class TextFill(val id: String) : GradientTarget
    data object Background : GradientTarget
    /** A text's background box (its padded box, or the layer itself when it keeps its size). */
    data class TextBox(val id: String) : GradientTarget
    data class TextOutline(val id: String) : GradientTarget
    data class TextHighlight(val id: String) : GradientTarget
    /** A shape's or photo's border. */
    data class Border(val id: String) : GradientTarget
}

enum class GradientHandleKind { START, END, CENTER, RADIUS, ANGLE }

/** A handle in the target's own box coordinates (0..w × 0..h). */
data class GradientHandle(val kind: GradientHandleKind, val local: Vec2)

/** The area a gradient spans: its box size and the box-to-artboard transform. */
data class GradientArea(val toArtboard: Affine, val w: Float, val h: Float)

object GradientHandles {

    fun fillOf(p: Project, t: GradientTarget): Fill? = when (t) {
        is GradientTarget.ShapeFill -> (p.findNode(t.id) as? ShapeNode)?.fill
        is GradientTarget.TextFill -> (p.findNode(t.id) as? TextNode)?.style?.fill
        GradientTarget.Background -> p.background
        is GradientTarget.TextBox -> (p.findNode(t.id) as? TextNode)?.style?.background?.paint
        is GradientTarget.TextOutline -> (p.findNode(t.id) as? TextNode)?.style?.stroke?.paint
        is GradientTarget.TextHighlight -> (p.findNode(t.id) as? TextNode)?.style?.highlight?.paint
        is GradientTarget.Border -> when (val n = p.findNode(t.id)) {
            is ShapeNode -> n.border?.paint
            is com.insula.gramtools.core.model.ImageNode -> n.border?.paint
            else -> null
        }
    }

    fun areaOf(p: Project, t: GradientTarget): GradientArea? = when (t) {
        is GradientTarget.ShapeFill, is GradientTarget.TextFill -> {
            val id = if (t is GradientTarget.ShapeFill) t.id else (t as GradientTarget.TextFill).id
            val n = p.findNode(id) ?: return null
            p.localToArtboard(id)?.let { GradientArea(it, n.size.width, n.size.height) }
        }
        GradientTarget.Background -> GradientArea(Affine.Identity, p.artboardWidth.toFloat(), p.artboardHeight.toFloat())
        is GradientTarget.TextBox -> {
            // Same area the renderer paints the box gradient across: the text box plus its padding.
            val n = p.findNode(t.id) as? TextNode
            val bg = n?.style?.background
            val m = p.localToArtboard(t.id)
            if (n == null || bg == null || m == null) null
            else if (bg.keepSize) GradientArea(m, n.size.width, n.size.height)
            else GradientArea(
                m * Affine.translate(-bg.left.toDouble(), -bg.top.toDouble()),
                n.size.width + bg.left + bg.right,
                n.size.height + bg.top + bg.bottom,
            )
        }
        is GradientTarget.TextOutline -> layerArea(p, t.id)
        is GradientTarget.TextHighlight -> layerArea(p, t.id)
        is GradientTarget.Border -> layerArea(p, t.id)
    }

    private fun layerArea(p: Project, id: String): GradientArea? {
        val n = p.findNode(id) ?: return null
        return p.localToArtboard(id)?.let { GradientArea(it, n.size.width, n.size.height) }
    }

    fun setFill(t: GradientTarget, fill: Fill, measure: TextHeight): Command = when (t) {
        is GradientTarget.ShapeFill -> Edits.setFill(listOf(t.id), fill)
        is GradientTarget.TextFill -> TextEdits.setStyle(listOf(t.id), measure) { it.copy(fill = fill) }
        GradientTarget.Background -> Edits.setBackground(fill)
        is GradientTarget.TextBox -> TextEdits.setStyle(listOf(t.id), measure) { it.copy(background = it.background?.withPaint(fill)) }
        is GradientTarget.TextOutline -> TextEdits.setStyle(listOf(t.id), measure) { it.copy(stroke = it.stroke?.withPaint(fill)) }
        is GradientTarget.TextHighlight -> TextEdits.setStyle(listOf(t.id), measure) { it.copy(highlight = it.highlight?.withPaint(fill)) }
        is GradientTarget.Border -> Command { p ->
            p.updateNode(t.id) { n ->
                when (n) {
                    is ShapeNode -> n.copy(border = n.border?.withPaint(fill))
                    is com.insula.gramtools.core.model.ImageNode -> n.copy(border = n.border?.withPaint(fill))
                    else -> n
                }
            }
        }
    }

    /** Handles for [fill] in a w × h box; empty for solid colors and photos. */
    fun handles(fill: Fill, w: Float, h: Float): List<GradientHandle> {
        val c = Vec2(w / 2f, h / 2f)
        return when (fill) {
            is Fill.LinearGradient -> {
                val (a, b) = linearEnds(fill, w, h)
                listOf(GradientHandle(GradientHandleKind.START, a), GradientHandle(GradientHandleKind.END, b))
            }
            is Fill.RadialGradient -> {
                val center = Vec2(fill.center.x * w, fill.center.y * h)
                listOf(
                    GradientHandle(GradientHandleKind.CENTER, center),
                    GradientHandle(GradientHandleKind.RADIUS, Vec2(center.x + fill.radius * max(w, h), center.y)),
                )
            }
            is Fill.SweepGradient -> {
                val center = Vec2(fill.center.x * w, fill.center.y * h)
                val r = Math.toRadians(fill.angleDegrees.toDouble())
                val len = 0.35f * min(w, h)
                listOf(
                    GradientHandle(GradientHandleKind.CENTER, center),
                    GradientHandle(GradientHandleKind.ANGLE, Vec2(center.x + cos(r).toFloat() * len, center.y + sin(r).toFloat() * len)),
                )
            }
            else -> emptyList()
        }
    }

    /** [fill] after dragging handle [kind] to [p] (box coordinates). */
    fun dragged(fill: Fill, kind: GradientHandleKind, p: Vec2, w: Float, h: Float): Fill {
        fun angleFrom(o: Vec2, to: Vec2) = ((Math.toDegrees(atan2((to.y - o.y).toDouble(), (to.x - o.x).toDouble())).toFloat() + 360f) % 360f)
        val c = Vec2(w / 2f, h / 2f)
        return when (fill) {
            is Fill.LinearGradient -> {
                // The dragged end goes exactly under the finger (inside or outside the object).
                val (a, b) = linearEnds(fill, w, h)
                val start = if (kind == GradientHandleKind.START) p else a
                val end = if (kind == GradientHandleKind.END) p else b
                if (start == end) fill
                else fill.copy(
                    start = Vec2(start.x / w, start.y / h),
                    end = Vec2(end.x / w, end.y / h),
                    angleDegrees = angleFrom(start, end),
                )
            }
            is Fill.RadialGradient -> when (kind) {
                GradientHandleKind.CENTER -> fill.copy(center = Vec2((p.x / w).coerceIn(-1f, 2f), (p.y / h).coerceIn(-1f, 2f)))
                GradientHandleKind.RADIUS -> {
                    val center = Vec2(fill.center.x * w, fill.center.y * h)
                    fill.copy(radius = (hypot(p.x - center.x, p.y - center.y) / max(w, h)).coerceIn(0.05f, 2f))
                }
                else -> fill
            }
            is Fill.SweepGradient -> when (kind) {
                GradientHandleKind.CENTER -> fill.copy(center = Vec2((p.x / w).coerceIn(-1f, 2f), (p.y / h).coerceIn(-1f, 2f)))
                GradientHandleKind.ANGLE -> fill.copy(angleDegrees = angleFrom(Vec2(fill.center.x * w, fill.center.y * h), p))
                else -> fill
            }
            else -> fill
        }
    }

    /**
     * A linear gradient's two ends in box coordinates: its own points when set, otherwise the same
     * automatic ends the renderer uses (spanning the box along the angle; reflected starts mid-box).
     */
    fun linearEnds(fill: Fill.LinearGradient, w: Float, h: Float): Pair<Vec2, Vec2> {
        val st = fill.start
        val en = fill.end
        if (st != null && en != null) return Vec2(st.x * w, st.y * h) to Vec2(en.x * w, en.y * h)
        val c = Vec2(w / 2f, h / 2f)
        val r = Math.toRadians(fill.angleDegrees.toDouble())
        val dx = cos(r).toFloat()
        val dy = sin(r).toFloat()
        val half = abs(w / 2f * dx) + abs(h / 2f * dy)
        val start = if (fill.reflect) c else Vec2(c.x - dx * half, c.y - dy * half)
        return start to Vec2(c.x + dx * half, c.y + dy * half)
    }

    /** Turns a linear gradient to [degrees] around the middle of its current ends, keeping its length. */
    fun rotated(fill: Fill.LinearGradient, degrees: Float): Fill.LinearGradient {
        val st = fill.start
        val en = fill.end
        if (st == null || en == null) return fill.copy(angleDegrees = degrees)
        val mx = (st.x + en.x) / 2f
        val my = (st.y + en.y) / 2f
        val half = hypot(en.x - st.x, en.y - st.y) / 2f
        val r = Math.toRadians(degrees.toDouble())
        val dx = (cos(r) * half).toFloat()
        val dy = (sin(r) * half).toFloat()
        return fill.copy(angleDegrees = degrees, start = Vec2(mx - dx, my - dy), end = Vec2(mx + dx, my + dy))
    }
}
