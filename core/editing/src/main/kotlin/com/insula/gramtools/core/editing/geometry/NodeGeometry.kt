package com.insula.gramtools.core.editing.geometry

import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskGeometry
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.valueAt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Maps a node's local box [0..width]×[0..height] into its parent's space.
 * Same order as DocumentRenderer: translate(position) · rotate · scale · translate(−pivot·size).
 */
fun Node.localToParent(timeMs: Long = GeometryTime.timeMs): Affine {
    val p = transform.position.valueAt(timeMs)
    val s = transform.scale.valueAt(timeMs)
    val r = transform.rotation.valueAt(timeMs)
    return Affine.translate(p.x.toDouble(), p.y.toDouble()) *
        Affine.rotateDegrees(r.toDouble()) *
        Affine.scale(s.x.toDouble(), s.y.toDouble()) *
        Affine.translate(-(transform.pivot.x * size.width).toDouble(), -(transform.pivot.y * size.height).toDouble())
}

/** Maps a node's parent space into the artboard (identity for top-level layers). */
fun Project.parentToArtboard(id: String, timeMs: Long = GeometryTime.timeMs): Affine {
    val path = pathTo(id) ?: return Affine.Identity
    return path.dropLast(1).fold(Affine.Identity) { acc, ancestor -> acc * ancestor.localToParent(timeMs) }
}

/** Maps a node's local box into the artboard. */
fun Project.localToArtboard(id: String, timeMs: Long = GeometryTime.timeMs): Affine? {
    val node = findNode(id) ?: return null
    return parentToArtboard(id, timeMs) * node.localToParent(timeMs)
}

/** The four corners of [node]'s box after [toSpace], clockwise from top-left. */
fun Node.corners(toSpace: Affine): List<Vec2> {
    val w = size.width
    val h = size.height
    return listOf(Vec2(0f, 0f), Vec2(w, 0f), Vec2(w, h), Vec2(0f, h)).map(toSpace::map)
}

/** Axis-aligned bounds of points. */
fun boundsOf(points: List<Vec2>): Rect {
    require(points.isNotEmpty())
    return Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
}

fun Rect.union(other: Rect) = Rect(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))

val Rect.centerX: Float get() = (left + right) / 2f
val Rect.centerY: Float get() = (top + bottom) / 2f

/** Axis-aligned bounds of a node on the artboard (rotation included). */
fun Project.artboardBounds(id: String, timeMs: Long = GeometryTime.timeMs): Rect? {
    val node = findNode(id) ?: return null
    return boundsOf(node.corners(parentToArtboard(id, timeMs) * node.localToParent(timeMs)))
}

/** Combined artboard bounds of several nodes, or null if none exist. */
fun Project.artboardBounds(ids: Collection<String>, timeMs: Long = GeometryTime.timeMs): Rect? =
    ids.mapNotNull { artboardBounds(it, timeMs) }.reduceOrNull(Rect::union)

/**
 * Finds what is under [point] (artboard pixels). Returns the path from the top-level layer down to
 * the deepest shape hit, so the caller can pick a top-level object or a child inside a group.
 * Hidden, locked and fully transparent objects are skipped. [tolerance] (artboard pixels) widens
 * the target for thin or small shapes.
 */
fun Project.hitTest(point: Vec2, tolerance: Float = 0f, timeMs: Long = GeometryTime.timeMs): List<Node>? =
    hitIn(layers, Affine.Identity, point, tolerance, timeMs)

private fun hitIn(nodes: List<Node>, parent: Affine, point: Vec2, tolerance: Float, timeMs: Long): List<Node>? {
    for (node in nodes.asReversed()) { // front-most first
        if (node.hidden || node.locked || node.opacity.valueAt(timeMs) <= 0f) continue
        val toArtboard = parent * node.localToParent(timeMs)
        when (node) {
            is GroupNode -> hitIn(node.children, toArtboard, point, tolerance, timeMs)?.let { return listOf(node) + it }
            // A collage: a cell under the finger (so double-tap can reach it), else the collage's gaps and margin.
            is com.insula.gramtools.core.model.CollageNode -> {
                hitIn(node.laidOutCells(), toArtboard, point, tolerance, timeMs)?.let { return listOf(node) + it }
                val inverse = toArtboard.invert() ?: continue
                val local = inverse.map(point)
                val localTolerance = tolerance / sqrt(abs(toArtboard.determinant)).toFloat().coerceAtLeast(1e-6f)
                if (local.x >= -localTolerance && local.y >= -localTolerance &&
                    local.x <= node.size.width + localTolerance && local.y <= node.size.height + localTolerance
                ) return listOf(node)
            }
            // Text is hit by its whole box (easier to grab than individual letters).
            is com.insula.gramtools.core.model.TextNode -> {
                val inverse = toArtboard.invert() ?: continue
                val local = inverse.map(point)
                val localTolerance = tolerance / sqrt(abs(toArtboard.determinant)).toFloat().coerceAtLeast(1e-6f)
                if (local.x >= -localTolerance && local.y >= -localTolerance &&
                    local.x <= node.size.width + localTolerance && local.y <= node.size.height + localTolerance
                ) return listOf(node)
            }
            is ImageNode -> {
                val inverse = toArtboard.invert() ?: continue
                val localTolerance = tolerance / sqrt(abs(toArtboard.determinant)).toFloat().coerceAtLeast(1e-6f)
                if (node.containsLocal(inverse.map(point), localTolerance)) return listOf(node)
            }
            is ShapeNode -> {
                val inverse = toArtboard.invert() ?: continue
                val local = inverse.map(point)
                // Convert the artboard tolerance into local units using the transform's average scale.
                val localTolerance = tolerance / sqrt(abs(toArtboard.determinant)).toFloat().coerceAtLeast(1e-6f)
                if (node.containsLocal(local, localTolerance)) return listOf(node)
            }
        }
    }
    return null
}

/** True if [p] (local coordinates) is inside the image's mask, grown by [tolerance]. */
fun ImageNode.containsLocal(p: Vec2, tolerance: Float = 0f): Boolean {
    val w = size.width
    val h = size.height
    if (p.x < -tolerance || p.y < -tolerance || p.x > w + tolerance || p.y > h + tolerance) return false
    return when (mask) {
        MaskShape.RECT -> roundedRectContains(p, w, h, cornerRadius, tolerance)
        MaskShape.ELLIPSE -> ellipseContains(p, w, h, tolerance)
        MaskShape.ARCH -> {
            val r = MaskGeometry.archRadius(w, h)
            if (p.y >= r) true
            else {
                val dx = p.x - w / 2f
                val dy = p.y - r
                // Within the half circle on top; the corners beside it are empty.
                sqrt(dx * dx + dy * dy) <= r + tolerance
            }
        }
        MaskShape.HEXAGON -> polyHit(p, tolerance) { ww, hh -> MaskGeometry.hexagon(ww, hh) }
        MaskShape.POLYGON -> polyHit(p, tolerance) { ww, hh -> MaskGeometry.polygon(ww, hh, maskSides) }
        MaskShape.STAR -> polyHit(p, tolerance) { ww, hh -> MaskGeometry.star(ww, hh, maskSides, maskInner) }
        // Curved outlines: the layer box is close enough to pick them up.
        MaskShape.HEART, MaskShape.SPEECH -> true
    }
}

/** Inside the polygon, or inside a copy grown by [tolerance] on every side. */
private inline fun ImageNode.polyHit(p: Vec2, tolerance: Float, shape: (Float, Float) -> List<Vec2>): Boolean {
    val w = size.width
    val h = size.height
    return polygonContains(shape(w, h), p) ||
        (tolerance > 0f && polygonContains(shape(w + 2 * tolerance, h + 2 * tolerance), Vec2(p.x + tolerance, p.y + tolerance)))
}

private fun ellipseContains(p: Vec2, w: Float, h: Float, tolerance: Float): Boolean {
    val rx = w / 2f + tolerance
    val ry = h / 2f + tolerance
    if (rx <= 0f || ry <= 0f) return false
    val dx = (p.x - w / 2f) / rx
    val dy = (p.y - h / 2f) / ry
    return dx * dx + dy * dy <= 1f
}

private fun roundedRectContains(p: Vec2, w: Float, h: Float, radius: Float, tolerance: Float): Boolean {
    val r = min(radius, min(w, h) / 2f)
    if (r <= 0f) return true
    val cx = when {
        p.x < r -> r
        p.x > w - r -> w - r
        else -> return true
    }
    val cy = when {
        p.y < r -> r
        p.y > h - r -> h - r
        else -> return true
    }
    val dx = p.x - cx
    val dy = p.y - cy
    return sqrt(dx * dx + dy * dy) <= r + tolerance
}

/** Even-odd ray casting. */
private fun polygonContains(poly: List<Vec2>, p: Vec2): Boolean {
    var inside = false
    var j = poly.lastIndex
    for (i in poly.indices) {
        val a = poly[i]
        val b = poly[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

/** True if [p] (local coordinates) is inside the shape, grown by [tolerance]. */
fun ShapeNode.containsLocal(p: Vec2, tolerance: Float = 0f): Boolean {
    val w = size.width
    val h = size.height
    if (p.x < -tolerance || p.y < -tolerance || p.x > w + tolerance || p.y > h + tolerance) return false
    return when (shape) {
        ShapeType.ARROW -> true // easy to grab: anywhere in the arrow's box
        ShapeType.ELLIPSE -> {
            val rx = w / 2f + tolerance
            val ry = h / 2f + tolerance
            if (rx <= 0f || ry <= 0f) return false
            val dx = (p.x - w / 2f) / rx
            val dy = (p.y - h / 2f) / ry
            dx * dx + dy * dy <= 1f
        }
        ShapeType.RECT -> {
            val r = min(cornerRadius, min(w, h) / 2f)
            if (r <= 0f) return true
            // Inside a corner square: must also be inside that corner's circle.
            val cx = when {
                p.x < r -> r
                p.x > w - r -> w - r
                else -> return true
            }
            val cy = when {
                p.y < r -> r
                p.y > h - r -> h - r
                else -> return true
            }
            val dx = p.x - cx
            val dy = p.y - cy
            sqrt(dx * dx + dy * dy) <= r + tolerance
        }
    }
}

/**
 * The moment the editor's geometry (handles, touch, snapping) is worked out at: the playhead, so
 * keyframed layers are handled where they're drawn. 0 (the start) unless the editor sets it.
 */
object GeometryTime {
    @Volatile var timeMs: Long = 0L
}
