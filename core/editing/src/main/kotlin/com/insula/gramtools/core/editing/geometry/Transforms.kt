package com.insula.gramtools.core.editing.geometry

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt

/** A resize handle. [hx]/[hy] are −1 (left/top), 0 (middle) or 1 (right/bottom). */
enum class Handle(val hx: Int, val hy: Int) {
    TOP_LEFT(-1, -1), TOP(0, -1), TOP_RIGHT(1, -1), RIGHT(1, 0),
    BOTTOM_RIGHT(1, 1), BOTTOM(0, 1), BOTTOM_LEFT(-1, 1), LEFT(-1, 0);

    val isCorner: Boolean get() = hx != 0 && hy != 0
}

operator fun Vec2.plus(o: Vec2) = Vec2(x + o.x, y + o.y)
operator fun Vec2.minus(o: Vec2) = Vec2(x - o.x, y - o.y)

/** Shifts a position property, including any keyframes, by [delta]. */
fun Animatable<Vec2>.shiftedBy(delta: Vec2): Animatable<Vec2> =
    copy(value = value + delta, keyframes = keyframes.map { it.copy(value = it.value + delta) })

/** [start] moved by [artboardDelta], converted into the node's parent space. */
fun moved(start: Node, parentToArtboard: Affine, artboardDelta: Vec2): Node {
    val inverse = parentToArtboard.invert() ?: return start
    val delta = inverse.mapVector(artboardDelta)
    return start.withCommon(transform = start.transform.copy(position = start.transform.position.shiftedBy(delta)))
}

/**
 * [start] resized by dragging [handle] to [pointer] (artboard pixels). The opposite side or corner
 * stays fixed. Shapes change size (crisp edges); groups change scale (children keep their layout).
 * With [keepAspect], corner handles keep the width/height ratio.
 */
fun resized(
    start: Node,
    parentToArtboard: Affine,
    handle: Handle,
    pointer: Vec2,
    keepAspect: Boolean,
    minSize: Float = 1f,
): Node {
    val toParent = parentToArtboard.invert() ?: return start
    val t = start.transform
    val w = start.size.width
    val h = start.size.height
    val sx = t.scale.value.x
    val sy = t.scale.value.y
    val ew = w * sx // effective (scaled) size
    val eh = h * sy
    if (ew <= 0f || eh <= 0f) return start

    // The fixed point, as a fraction of the box.
    val fx = if (handle.hx == 1) 0f else if (handle.hx == -1) 1f else t.pivot.x
    val fy = if (handle.hy == 1) 0f else if (handle.hy == -1) 1f else t.pivot.y
    val toParentFromLocal = start.localToParent()
    val anchor = toParentFromLocal.map(Vec2(fx * w, fy * h))

    val rotation = t.rotation.value.toDouble()
    val d = Affine.rotateDegrees(-rotation).mapVector(toParent.map(pointer) - anchor)
    var newEw = if (handle.hx != 0) max(minSize, d.x * handle.hx) else ew
    var newEh = if (handle.hy != 0) max(minSize, d.y * handle.hy) else eh
    if (keepAspect && !handle.isCorner) {
        // An edge with proportions locked: the other side follows, centered.
        if (handle.hx != 0) newEh = eh * newEw / ew else newEw = ew * newEh / eh
    } else if (keepAspect && handle.isCorner) {
        val k = max(max(newEw / ew, newEh / eh), max(minSize / ew, minSize / eh))
        newEw = ew * k
        newEh = eh * k
    }

    val offset = Affine.rotateDegrees(rotation).mapVector(Vec2((t.pivot.x - fx) * newEw, (t.pivot.y - fy) * newEh))
    val newPosition = anchor + offset
    val shifted = t.position.shiftedBy(newPosition - t.position.value)
    return when (start) {
        is ShapeNode -> start.copy(
            size = Size(newEw / sx, newEh / sy),
            transform = t.copy(position = shifted),
        )
        is ImageNode -> start.copy(
            size = Size(newEw / sx, newEh / sy),
            transform = t.copy(position = shifted),
        )
        // Text: the editor then re-measures the height (and scales the size for corner handles).
        is com.insula.gramtools.core.model.TextNode -> start.copy(
            size = Size(newEw / sx, newEh / sy),
            transform = t.copy(position = shifted),
        )
        is GroupNode -> start.copy(
            transform = t.copy(
                position = shifted,
                scale = t.scale.copy(value = Vec2(sx * newEw / ew, sy * newEh / eh)),
            ),
        )
        // A collage re-flows its cells into the new size, keeping gaps even and photos uncropped.
        is com.insula.gramtools.core.model.CollageNode ->
            com.insula.gramtools.core.editing.CollageEdits.resized(start, Size(newEw / sx, newEh / sy)).copy(transform = t.copy(position = shifted))
    }
}

/**
 * [start] rotated by the angle the pointer swept around the node's pivot, from [pointerStart]
 * to [pointerNow] (artboard pixels). With [snap], snaps to multiples of 45° within 3°.
 */
fun rotated(start: Node, parentToArtboard: Affine, pointerStart: Vec2, pointerNow: Vec2, snap: Boolean): Node {
    val pivot = parentToArtboard.map(start.transform.position.value)
    val a0 = atan2((pointerStart.y - pivot.y).toDouble(), (pointerStart.x - pivot.x).toDouble())
    val a1 = atan2((pointerNow.y - pivot.y).toDouble(), (pointerNow.x - pivot.x).toDouble())
    var degrees = normalizeDegrees(start.transform.rotation.value + Math.toDegrees(a1 - a0).toFloat())
    if (snap) degrees = snapAngle(degrees)
    return start.withCommon(transform = start.transform.copy(rotation = start.transform.rotation.copy(value = degrees)))
}

/** Snaps to the nearest multiple of [step] when within [tolerance] degrees. */
fun snapAngle(degrees: Float, step: Float = 45f, tolerance: Float = 3f): Float {
    val nearest = (degrees / step).roundToInt() * step
    return if (abs(degrees - nearest) <= tolerance) normalizeDegrees(nearest) else degrees
}

/** Maps any angle into (−180, 180]. */
fun normalizeDegrees(degrees: Float): Float {
    var d = degrees % 360f
    if (d > 180f) d -= 360f
    if (d <= -180f) d += 360f
    return d
}
