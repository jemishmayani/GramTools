package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import kotlin.math.abs

enum class SnapKind { ARTBOARD, SLIDE, OBJECT, SAFE_ZONE, GRID }

/** A vertical (x) or horizontal (y) line that things can snap to, in artboard pixels. */
data class SnapLine(val value: Float, val kind: SnapKind)

data class SnapTargets(val xs: List<SnapLine>, val ys: List<SnapLine>)

/** How far to shift to snap, and the lines to show. Zero shift and no lines means no snap. */
data class SnapResult(val dx: Float, val dy: Float, val linesX: List<SnapLine>, val linesY: List<SnapLine>) {
    companion object {
        val None = SnapResult(0f, 0f, emptyList(), emptyList())
    }
}

object Snapping {

    /**
     * Lines to snap to: artboard edges and center, each slide's edges and center, and the edges and
     * centers of every visible top-level object not in [exclude]. Safe-zone and grid lines are passed in.
     */
    fun targets(
        project: Project,
        exclude: Set<String>,
        extraX: List<SnapLine> = emptyList(),
        extraY: List<SnapLine> = emptyList(),
    ): SnapTargets {
        val xs = mutableListOf<SnapLine>()
        val ys = mutableListOf<SnapLine>()
        val art = project.artboardRect()
        xs += listOf(art.left, art.centerX, art.right).map { SnapLine(it, SnapKind.ARTBOARD) }
        ys += listOf(art.top, art.centerY, art.bottom).map { SnapLine(it, SnapKind.ARTBOARD) }
        if (project.slides.size > 1) {
            project.slides.indices.forEach { i ->
                val r = project.slideRect(i)
                xs += listOf(r.left, r.centerX, r.right).map { SnapLine(it, SnapKind.SLIDE) }
            }
        }
        project.layers.filter { !it.hidden && it.id !in exclude }.forEach { node ->
            val b = project.artboardBounds(node.id) ?: return@forEach
            xs += listOf(b.left, b.centerX, b.right).map { SnapLine(it, SnapKind.OBJECT) }
            ys += listOf(b.top, b.centerY, b.bottom).map { SnapLine(it, SnapKind.OBJECT) }
        }
        return SnapTargets(dedupe(xs + extraX), dedupe(ys + extraY))
    }

    /** Lines at the same position keep the highest-priority kind (artboard first). */
    private fun dedupe(lines: List<SnapLine>) =
        lines.groupBy { it.value }.map { (_, same) -> same.minBy { it.kind.ordinal } }

    /**
     * Snaps a moving box: its left, center and right are tested against the x lines, and its top,
     * middle and bottom against the y lines. The nearest line within [threshold] wins on each axis.
     */
    fun snapMove(bounds: Rect, targets: SnapTargets, threshold: Float): SnapResult {
        val x = nearest(listOf(bounds.left, bounds.centerX, bounds.right), targets.xs, threshold)
        val y = nearest(listOf(bounds.top, bounds.centerY, bounds.bottom), targets.ys, threshold)
        val dx = x?.first ?: 0f
        val dy = y?.first ?: 0f
        // Show every line the snapped box now touches, e.g. both edges matching objects.
        val linesX = if (x == null) emptyList() else touching(listOf(bounds.left, bounds.centerX, bounds.right).map { it + dx }, targets.xs)
        val linesY = if (y == null) emptyList() else touching(listOf(bounds.top, bounds.centerY, bounds.bottom).map { it + dy }, targets.ys)
        return SnapResult(dx, dy, linesX, linesY)
    }

    /** Snaps a single value (a resized edge). Returns the snapped value and its line, or null. */
    fun snapValue(value: Float, lines: List<SnapLine>, threshold: Float): Pair<Float, SnapLine>? =
        nearest(listOf(value), lines, threshold)?.let { (shift, line) -> (value + shift) to line }

    /** Converts an on-screen snap distance into artboard pixels at the current [zoom]. */
    fun threshold(screenPx: Float, zoom: Float): Float = screenPx / zoom.coerceAtLeast(1e-3f)

    private fun nearest(edges: List<Float>, lines: List<SnapLine>, threshold: Float): Pair<Float, SnapLine>? {
        var best: Pair<Float, SnapLine>? = null
        for (edge in edges) for (line in lines) {
            val shift = line.value - edge
            if (abs(shift) <= threshold && (best == null || abs(shift) < abs(best.first))) best = shift to line
        }
        return best
    }

    private fun touching(edges: List<Float>, lines: List<SnapLine>) =
        lines.filter { line -> edges.any { abs(it - line.value) < 0.01f } }
}
