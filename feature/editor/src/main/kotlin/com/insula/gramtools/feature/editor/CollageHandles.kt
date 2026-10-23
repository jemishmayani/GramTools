package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2

/**
 * One draggable piece of a collage divider: inner line [line] (vertical lines are the layout's
 * columns), from [a] to [b] with its grip at [grip], all in artboard pixels. A grid line can split
 * cells along only part of its length; each such stretch is its own divider piece.
 */
internal class Divider(val vertical: Boolean, val line: Int, val a: Vec2, val b: Vec2, val grip: Vec2)

/** The dividers of collage [id] that can be dragged (where a line really separates two cells). */
internal fun collageDividers(project: Project, id: String): List<Divider> {
    val c = project.findNode(id) as? CollageNode ?: return emptyList()
    val m = project.localToArtboard(id) ?: return emptyList()
    val xs = c.layout.xs
    val ys = c.layout.ys
    val innerW = c.size.width - 2 * c.margin
    val innerH = c.size.height - 2 * c.margin
    fun x(f: Float) = c.margin + f * innerW
    fun y(f: Float) = c.margin + f * innerH
    val out = ArrayList<Divider>()
    // Stretches where a line separates cells: runs of grid rows (or columns) with a cell edge on that line.
    fun runs(count: Int, splits: (Int) -> Boolean): List<IntRange> {
        val result = ArrayList<IntRange>()
        var start = -1
        for (i in 0..count) {
            val on = i < count && splits(i)
            if (on && start < 0) start = i
            if (!on && start >= 0) { result += start until i; start = -1 }
        }
        return result
    }
    c.layout.columns.indices.forEach { k ->
        val gridLine = k + 1
        runs(ys.size - 1) { r -> c.layout.areas.any { it.col1 == gridLine && r >= it.row0 && r < it.row1 } }.forEach { rows ->
            val lx = x(xs[gridLine])
            val a = m.map(Vec2(lx, y(ys[rows.first])))
            val b = m.map(Vec2(lx, y(ys[rows.last + 1])))
            out += Divider(true, k, a, b, Vec2((a.x + b.x) / 2f, (a.y + b.y) / 2f))
        }
    }
    c.layout.rows.indices.forEach { k ->
        val gridLine = k + 1
        runs(xs.size - 1) { col -> c.layout.areas.any { it.row1 == gridLine && col >= it.col0 && col < it.col1 } }.forEach { cols ->
            val ly = y(ys[gridLine])
            val a = m.map(Vec2(x(xs[cols.first]), ly))
            val b = m.map(Vec2(x(xs[cols.last + 1]), ly))
            out += Divider(false, k, a, b, Vec2((a.x + b.x) / 2f, (a.y + b.y) / 2f))
        }
    }
    return out
}

/** Where artboard point [p] falls across collage [id]'s inner area, as a 0..1 fraction (x when [vertical], else y). */
internal fun collageFraction(project: Project, id: String, p: Vec2, vertical: Boolean): Float? {
    val c = project.findNode(id) as? CollageNode ?: return null
    val local = project.localToArtboard(id)?.invert()?.map(p) ?: return null
    return if (vertical) (local.x - c.margin) / (c.size.width - 2 * c.margin).coerceAtLeast(1f)
    else (local.y - c.margin) / (c.size.height - 2 * c.margin).coerceAtLeast(1f)
}
