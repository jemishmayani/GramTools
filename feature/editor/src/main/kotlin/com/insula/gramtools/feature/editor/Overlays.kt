package com.insula.gramtools.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.isCollageCell
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2

/** Editor-only drawing. None of this is ever rendered into thumbnails or exports. */
class OverlayStyle(
    val accent: Color,
    val handleFill: Color,
    val marqueeFill: Color,
    val strokePx: Float,
    val handleRadiusPx: Float,
    val rotationOffsetPx: Float,
    val dash: PathEffect,
)

private fun Vec2.o() = Offset(x, y)

private fun DrawScope.outline(points: List<Vec2>, color: Color, width: Float, effect: PathEffect? = null) {
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, color, style = Stroke(width, pathEffect = effect))
}

fun DrawScope.drawSelection(
    project: Project,
    selection: Set<String>,
    v: Viewport,
    s: OverlayStyle,
    showHandles: Boolean = true,
    rotationHandle: Boolean = true,
    /** A collage cell a dragged photo would swap with. */
    dropTarget: String? = null,
) {
    dropTarget?.let { id ->
        val node = project.findNode(id)
        val m = project.localToArtboard(id)
        if (node != null && m != null) {
            val w = node.size.width
            val h = node.size.height
            outline(listOf(Vec2(0f, 0f), Vec2(w, 0f), Vec2(w, h), Vec2(0f, h)).map { v.toScreen(m.map(it)) }, s.accent, s.strokePx * 3f)
        }
    }
    if (selection.isEmpty()) return
    // Each selected object's own outline.
    for (id in selection) {
        val node = project.findNode(id) ?: continue
        val m = project.localToArtboard(id) ?: continue
        val w = node.size.width
        val h = node.size.height
        outline(listOf(Vec2(0f, 0f), Vec2(w, 0f), Vec2(w, h), Vec2(0f, h)).map { v.toScreen(m.map(it)) }, s.accent, s.strokePx)
    }
    if (!showHandles) return
    // A collage cell's frame comes from its layout: no handles.
    if (selection.size == 1 && project.isCollageCell(selection.single())) return
    if (selection.size == 1) {
        // A collage: a grip on every divider (drag to resize the cells beside it).
        if (project.findNode(selection.single()) is com.insula.gramtools.core.model.CollageNode) {
            collageDividers(project, selection.single()).forEach { d ->
                val a = v.toScreen(d.a)
                val b = v.toScreen(d.b)
                drawLine(s.accent, a.o(), b.o(), s.strokePx, pathEffect = s.dash)
                val g = v.toScreen(d.grip)
                val long = s.handleRadiusPx * 1.6f
                val short = s.handleRadiusPx * 0.7f
                val size = if (d.vertical) Size(short * 2f, long * 2f) else Size(long * 2f, short * 2f)
                val topLeft = Offset(g.x - size.width / 2f, g.y - size.height / 2f)
                val r = androidx.compose.ui.geometry.CornerRadius(short, short)
                drawRoundRect(s.handleFill, topLeft, size, r)
                drawRoundRect(s.accent, topLeft, size, r, style = Stroke(s.strokePx))
            }
        }
        val layout = handleLayout(project, selection.single(), v, s.rotationOffsetPx) ?: return
        if (rotationHandle) drawLine(s.accent, layout.topMid.o(), layout.rotation.o(), s.strokePx)
        (if (rotationHandle) layout.handles.values + layout.rotation else layout.handles.values).forEach { p ->
            drawCircle(s.handleFill, s.handleRadiusPx, p.o())
            drawCircle(s.accent, s.handleRadiusPx, p.o(), style = Stroke(s.strokePx))
        }
    } else {
        // One combined box for a multi-selection.
        val b = project.artboardBounds(selection) ?: return
        val tl = v.toScreen(Vec2(b.left, b.top))
        val br = v.toScreen(Vec2(b.right, b.bottom))
        drawRect(s.accent, tl.o(), Size(br.x - tl.x, br.y - tl.y), style = Stroke(s.strokePx, pathEffect = s.dash))
    }
}

fun DrawScope.drawGestureVisuals(project: Project, visuals: GestureVisuals, v: Viewport, s: OverlayStyle) {
    val top = v.toScreen(Vec2(0f, 0f)).y
    val bottom = v.toScreen(Vec2(0f, project.artboardHeight.toFloat())).y
    val left = v.toScreen(Vec2(0f, 0f)).x
    val right = v.toScreen(Vec2(project.artboardWidth.toFloat(), 0f)).x
    visuals.snapX.forEach { line ->
        val x = v.toScreen(Vec2(line.value, 0f)).x
        drawLine(s.accent, Offset(x, top), Offset(x, bottom), s.strokePx)
    }
    visuals.snapY.forEach { line ->
        val y = v.toScreen(Vec2(0f, line.value)).y
        drawLine(s.accent, Offset(left, y), Offset(right, y), s.strokePx)
    }
    visuals.marquee?.let { r ->
        val tl = v.toScreen(Vec2(r.left, r.top))
        val br = v.toScreen(Vec2(r.right, r.bottom))
        val size = Size(br.x - tl.x, br.y - tl.y)
        drawRect(s.marqueeFill, tl.o(), size)
        drawRect(s.accent, tl.o(), size, style = Stroke(s.strokePx))
    }
}
