package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.TextEdits
import com.insula.gramtools.core.editing.TextHeight
import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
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
    }

    fun areaOf(p: Project, t: GradientTarget): GradientArea? = when (t) {
        is GradientTarget.ShapeFill, is GradientTarget.TextFill -> {
            val id = if (t is GradientTarget.ShapeFill) t.id else (t as GradientTarget.TextFill).id
            val n = p.findNode(id) ?: return null
            p.localToArtboard(id)?.let { GradientArea(it, n.size.width, n.size.height) }
        }
        GradientTarget.Background -> GradientArea(Affine.Identity, p.artboardWidth.toFloat(), p.artboardHeight.toFloat())
    }

    fun setFill(t: GradientTarget, fill: Fill, measure: TextHeight): Command = when (t) {
        is GradientTarget.ShapeFill -> Edits.setFill(listOf(t.id), fill)
        is GradientTarget.TextFill -> TextEdits.setStyle(listOf(t.id), measure) { it.copy(fill = fill) }
        GradientTarget.Background -> Edits.setBackground(fill)
    }

    /** Handles for [fill] in a w × h box; empty for solid colors and photos. */
    fun handles(fill: Fill, w: Float, h: Float): List<GradientHandle> {
        val c = Vec2(w / 2f, h / 2f)
        return when (fill) {
            is Fill.LinearGradient -> {
                // The same endpoints the renderer uses: the gradient spans the box along its direction.
                val r = Math.toRadians(fill.angleDegrees.toDouble())
                val dx = cos(r).toFloat()
                val dy = sin(r).toFloat()
                val half = abs(w / 2f * dx) + abs(h / 2f * dy)
                val start = if (fill.reflect) c else Vec2(c.x - dx * half, c.y - dy * half)
                listOf(
                    GradientHandle(GradientHandleKind.START, start),
                    GradientHandle(GradientHandleKind.END, Vec2(c.x + dx * half, c.y + dy * half)),
                )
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
            is Fill.LinearGradient -> when (kind) {
                GradientHandleKind.END -> fill.copy(angleDegrees = angleFrom(c, p))
                GradientHandleKind.START -> fill.copy(angleDegrees = (angleFrom(p, c)))
                else -> fill
            }
            is Fill.RadialGradient -> when (kind) {
                GradientHandleKind.CENTER -> fill.copy(center = Vec2((p.x / w).coerceIn(0f, 1f), (p.y / h).coerceIn(0f, 1f)))
                GradientHandleKind.RADIUS -> {
                    val center = Vec2(fill.center.x * w, fill.center.y * h)
                    fill.copy(radius = (hypot(p.x - center.x, p.y - center.y) / max(w, h)).coerceIn(0.05f, 2f))
                }
                else -> fill
            }
            is Fill.SweepGradient -> when (kind) {
                GradientHandleKind.CENTER -> fill.copy(center = Vec2((p.x / w).coerceIn(0f, 1f), (p.y / h).coerceIn(0f, 1f)))
                GradientHandleKind.ANGLE -> fill.copy(angleDegrees = angleFrom(Vec2(fill.center.x * w, fill.center.y * h), p))
                else -> fill
            }
            else -> fill
        }
    }
}
