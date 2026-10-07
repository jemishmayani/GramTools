package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.ArrowGeometry
import com.insula.gramtools.core.model.ArrowStyle
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.math.max

/** Arrow edits: styles, drawn paths and moving the points of a path. */
object ArrowEdits {

    /** Applies [change] to the arrow style of every arrow among [ids]. */
    fun update(ids: Collection<String>, change: (ArrowStyle) -> ArrowStyle) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n -> (n as? ShapeNode)?.let { it.copy(arrow = change(it.arrow ?: ArrowStyle())) } ?: n }
        }
    }

    /** Applies [change] to whole arrow layers (path edits that also move the box). */
    fun updateArrow(id: String, change: (ShapeNode) -> ShapeNode) = Command { p ->
        p.updateNode(id) { n -> (n as? ShapeNode)?.let(change) ?: n }
    }

    /** Switches to a custom path. With no drawn path yet, it starts from the current line's shape. */
    fun customPath(style: ArrowStyle): ArrowStyle = style.copy(
        custom = true,
        points = if (style.points.size >= 2) style.points else ArrowGeometry.points(style.copy(custom = false)),
    )

    /**
     * Makes [node] follow a stroke drawn on the canvas ([stroke] in the layer's parent coordinates).
     * The stroke is tidied to its essential points ([tolerance] pixels) and the box fits it,
     * upright and unscaled. Returns null for a stroke too short to be a path.
     */
    fun fromStroke(node: ShapeNode, stroke: List<Vec2>, tolerance: Float): ShapeNode? {
        val pts = ArrowGeometry.simplify(dedupe(stroke), tolerance)
        if (pts.size < 2) return null
        val b = ArrowGeometry.bounds(pts)
        if (max(b.width, b.height) < tolerance * 2f) return null
        val style = node.arrow ?: ArrowStyle()
        val minSide = max(1f, style.thickness)
        val w = max(b.width, minSide)
        val h = max(b.height, minSide)
        val left = b.left - (w - b.width) / 2f
        val top = b.top - (h - b.height) / 2f
        val t = node.transform
        return node.copy(
            size = Size(w, h),
            transform = t.copy(
                position = t.position.copy(value = Vec2(left + t.pivot.x * w, top + t.pivot.y * h)),
                scale = t.scale.copy(value = Vec2.One),
                rotation = t.rotation.copy(value = 0f),
            ),
            arrow = style.copy(custom = true, points = pts.map { Vec2((it.x - left) / w, (it.y - top) / h) }),
        )
    }

    /** Consecutive touch samples at the same spot add nothing. */
    private fun dedupe(points: List<Vec2>): List<Vec2> = points.filterIndexed { i, p -> i == 0 || p != points[i - 1] }

    /** Moves point [index] of [node]'s path to [local] (box pixels, may be outside the box). */
    fun movePoint(node: ShapeNode, index: Int, local: Vec2): ShapeNode {
        val a = node.arrow ?: return node
        if (index !in a.points.indices) return node
        val w = node.size.width
        val h = node.size.height
        val moved = a.points.toMutableList().also { it[index] = Vec2(local.x / w, local.y / h) }
        return node.copy(arrow = a.copy(points = moved))
    }

    /**
     * Fits [node]'s box snugly around its path again (after points moved outside it) without moving
     * the drawing on the canvas. Rotation and scale are respected.
     */
    fun refit(node: ShapeNode): ShapeNode {
        val a = node.arrow ?: return node
        if (a.points.size < 2) return node
        val w0 = node.size.width
        val h0 = node.size.height
        val px = a.points.map { Vec2(it.x * w0, it.y * h0) }
        val b = ArrowGeometry.bounds(px)
        val minSide = max(1f, a.thickness)
        val w = max(b.width, minSide)
        val h = max(b.height, minSide)
        val left = b.left - (w - b.width) / 2f
        val top = b.top - (h - b.height) / 2f
        val t = node.transform
        val sx = left + t.pivot.x * w - t.pivot.x * w0
        val sy = top + t.pivot.y * h - t.pivot.y * h0
        val s = t.scale.value
        val shift = Affine.rotateDegrees(t.rotation.value.toDouble()).mapVector(Vec2(sx * s.x, sy * s.y))
        return node.copy(
            size = Size(w, h),
            transform = t.copy(position = t.position.copy(value = Vec2(t.position.value.x + shift.x, t.position.value.y + shift.y))),
            arrow = a.copy(points = px.map { Vec2((it.x - left) / w, (it.y - top) / h) }),
        )
    }

    /** Adds a point halfway along every piece of the path (more control). Capped at [MAX_POINTS]. */
    fun morePoints(style: ArrowStyle): ArrowStyle {
        val p = style.points
        if (p.size < 2 || p.size * 2 - 1 > MAX_POINTS) return style
        val out = ArrayList<Vec2>(p.size * 2)
        for (i in 0 until p.size - 1) {
            out += p[i]
            out += Vec2((p[i].x + p[i + 1].x) / 2f, (p[i].y + p[i + 1].y) / 2f)
        }
        out += p.last()
        return style.copy(points = out)
    }

    /** Drops the least important points (simpler path), keeping at least the two ends. */
    fun fewerPoints(style: ArrowStyle, boxW: Float, boxH: Float): ArrowStyle {
        val p = style.points
        if (p.size <= 2) return style
        val px = p.map { Vec2(it.x * boxW, it.y * boxH) }
        // Raise the tolerance until at least one point goes.
        var tol = max(1f, max(boxW, boxH) * 0.01f)
        var simpler = px
        repeat(12) {
            simpler = ArrowGeometry.simplify(px, tol)
            if (simpler.size < px.size) return style.copy(points = simpler.map { Vec2(it.x / boxW, it.y / boxH) })
            tol *= 1.8f
        }
        return style.copy(points = listOf(p.first(), p.last()))
    }

    const val MAX_POINTS = 40
}
