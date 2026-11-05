package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.SafeZones
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

const val PROFILE_GRID_LABEL = "Profile grid"

/** Grid lines and Instagram safe zones over the artboard. Editor-only. */
fun DrawScope.drawGuides(
    project: Project,
    settings: GuideSettings,
    v: Viewport,
    gridColor: Color,
    zoneColor: Color,
    cropColor: Color,
    style: OverlayStyle,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
) {
    val top = v.toScreen(Vec2(0f, 0f)).y
    val bottom = v.toScreen(Vec2(0f, project.artboardHeight.toFloat())).y
    val left = v.toScreen(Vec2(0f, 0f)).x
    val right = v.toScreen(Vec2(project.artboardWidth.toFloat(), 0f)).x
    val (xs, ys) = gridLines(project, settings.grid)
    xs.forEach { x -> val sx = v.toScreen(Vec2(x, 0f)).x; drawLine(gridColor, Offset(sx, top), Offset(sx, bottom), 1f) }
    ys.forEach { y -> val sy = v.toScreen(Vec2(0f, y)).y; drawLine(gridColor, Offset(left, sy), Offset(right, sy), 1f) }

    if (settings.safeZones) {
        val zones = SafeZones.forProject(project)
        zones.covered.forEach { r ->
            val tl = v.toScreen(Vec2(r.left, r.top))
            val br = v.toScreen(Vec2(r.right, r.bottom))
            drawRect(zoneColor, Offset(tl.x, tl.y), Size(br.x - tl.x, br.y - tl.y))
        }
        zones.gridCrop?.let { c ->
            val tl = v.toScreen(Vec2(c.left, c.top))
            val br = v.toScreen(Vec2(c.right, c.bottom))
            drawRect(cropColor, Offset(tl.x, tl.y), Size(br.x - tl.x, br.y - tl.y), style = Stroke(style.strokePx, pathEffect = style.dash))
            // Name the box: it's the profile-grid tile, not a general margin.
            val text = textMeasurer.measure(PROFILE_GRID_LABEL, labelStyle)
            val pad = 4.dp.toPx()
            val labelW = text.size.width + 2 * pad
            val labelH = text.size.height + pad
            if (labelW < br.x - tl.x - 2 * pad && labelH < br.y - tl.y) {
                val at = Offset(tl.x + pad, tl.y + pad)
                drawRoundRect(cropColor, at, Size(labelW, labelH), CornerRadius(pad))
                drawText(text, topLeft = Offset(at.x + pad, at.y + pad / 2))
            }
        }
    }
}

/** A ruler in artboard pixels along one axis, aligned with the canvas next to it. */
@Composable
fun Ruler(
    horizontal: Boolean,
    viewport: androidx.compose.runtime.State<Viewport?>,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    tickColor: Color,
    background: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        drawRect(background)
        val v = viewport.value ?: return@Canvas // read while drawing: a pinch redraws without recomposing
        val step = rulerStep(v.zoom, 64.dp.toPx())
        val minor = step / 5f
        val length = if (horizontal) size.width else size.height
        val thickness = if (horizontal) size.height else size.width
        val startArt = (if (horizontal) v.toArtboard(Vec2(0f, 0f)).x else v.toArtboard(Vec2(0f, 0f)).y)
        val endArt = (if (horizontal) v.toArtboard(Vec2(length, 0f)).x else v.toArtboard(Vec2(0f, length)).y)
        var i = floor(startArt / minor).toLong()
        val last = ceil(endArt / minor).toLong()
        while (i <= last) {
            val art = i * minor
            val screen = if (horizontal) v.toScreen(Vec2(art, 0f)).x else v.toScreen(Vec2(0f, art)).y
            val major = i % 5 == 0L
            val tick = if (major) thickness * 0.6f else thickness * 0.25f
            if (horizontal) {
                drawLine(tickColor, Offset(screen, thickness - tick), Offset(screen, thickness), 1f)
            } else {
                drawLine(tickColor, Offset(thickness - tick, screen), Offset(thickness, screen), 1f)
            }
            if (major) {
                val text = textMeasurer.measure(art.roundToInt().toString(), labelStyle)
                if (horizontal) {
                    drawText(text, topLeft = Offset(screen + 2.dp.toPx(), 0f))
                } else {
                    drawText(text, topLeft = Offset(1.dp.toPx(), screen + 1.dp.toPx()))
                }
            }
            i++
        }
        drawLine(tickColor, if (horizontal) Offset(0f, thickness - 0.5f) else Offset(thickness - 0.5f, 0f), if (horizontal) Offset(length, thickness - 0.5f) else Offset(thickness - 0.5f, length), 1f)
    }
}
