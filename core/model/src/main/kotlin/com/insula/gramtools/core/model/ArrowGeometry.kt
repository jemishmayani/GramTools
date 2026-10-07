package com.insula.gramtools.core.model

import kotlin.math.hypot

/** Pure geometry for arrows: the path they follow and how drawn strokes are tidied. */
object ArrowGeometry {

    /** One cubic Bézier piece from [from] to [to]. Equal controls to the ends draw a straight piece. */
    data class Cubic(val from: Vec2, val c1: Vec2, val c2: Vec2, val to: Vec2)

    /**
     * The path through [points] (box pixels) as cubic pieces. [smoothness] 0 joins the points with
     * straight lines and sharp corners; 1 rounds every corner into a flowing curve (Catmull-Rom).
     */
    fun smoothPath(points: List<Vec2>, smoothness: Float): List<Cubic> {
        if (points.size < 2) return emptyList()
        val k = smoothness.coerceIn(0f, 1f) / 5f
        return (0 until points.size - 1).map { i ->
            val p0 = points[maxOf(i - 1, 0)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[minOf(i + 2, points.size - 1)]
            Cubic(
                p1,
                Vec2(p1.x + (p2.x - p0.x) * k, p1.y + (p2.y - p0.y) * k),
                Vec2(p2.x - (p3.x - p1.x) * k, p2.y - (p3.y - p1.y) * k),
                p2,
            )
        }
    }

    /** The points (0..1 of the box) of [style]'s path, or of its straight/bent line when not custom. */
    fun points(style: ArrowStyle): List<Vec2> =
        if (style.usesPath) style.points
        else if (style.curve == 0f) listOf(Vec2(0f, 0.5f), Vec2(1f, 0.5f))
        // The bent line's middle: a quadratic through control (0.5, 0.5 - curve) peaks halfway there.
        else listOf(Vec2(0f, 0.5f), Vec2(0.5f, 0.5f - style.curve / 2f), Vec2(1f, 0.5f))

    /**
     * Drops points that add almost nothing (Ramer–Douglas–Peucker): a drawn stroke of hundreds of
     * touch samples becomes a few points that keep its shape within [tolerance] pixels.
     */
    fun simplify(points: List<Vec2>, tolerance: Float): List<Vec2> {
        if (points.size < 3) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        fun walk(first: Int, last: Int) {
            if (last <= first + 1) return
            var worst = -1f
            var at = -1
            for (i in first + 1 until last) {
                val d = distanceToSegment(points[i], points[first], points[last])
                if (d > worst) { worst = d; at = i }
            }
            if (worst > tolerance) {
                keep[at] = true
                walk(first, at)
                walk(at, last)
            }
        }
        walk(0, points.size - 1)
        return points.filterIndexed { i, _ -> keep[i] }
    }

    fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /** The bounding box of [points]. */
    fun bounds(points: List<Vec2>): Rect = Rect(
        points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y },
    )
}
