package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.SafeZones
import com.insula.gramtools.core.editing.SnapKind
import com.insula.gramtools.core.editing.SnapLine
import com.insula.gramtools.core.model.Project

enum class GridMode { OFF, THIRDS, FINE }

/** Editor overlay toggles. Session state, not part of the project. */
data class GuideSettings(
    val grid: GridMode = GridMode.OFF,
    val rulers: Boolean = false,
    val safeZones: Boolean = false,
)

/** Grid line positions (artboard pixels) for every slide. */
fun gridLines(p: Project, mode: GridMode): Pair<List<Float>, List<Float>> {
    if (mode == GridMode.OFF) return emptyList<Float>() to emptyList()
    val w = p.slideSize.width.toFloat()
    val h = p.slideSize.height.toFloat()
    val xs = mutableListOf<Float>()
    val ys = mutableListOf<Float>()
    when (mode) {
        GridMode.THIRDS -> {
            p.slides.indices.forEach { i -> xs += listOf(i * w + w / 3f, i * w + 2 * w / 3f) }
            ys += listOf(h / 3f, 2 * h / 3f)
        }
        GridMode.FINE -> {
            val step = w / 20f
            var x = step
            while (x < p.artboardWidth - 0.5f) { if (x % w > 0.5f) xs += x; x += step }
            var y = step
            while (y < h - 0.5f) { ys += y; y += step }
        }
        GridMode.OFF -> Unit
    }
    return xs to ys
}

/** Extra snap targets from visible guides: grid lines, and safe-zone and grid-crop edges. */
fun guideSnapLines(p: Project, s: GuideSettings): Pair<List<SnapLine>, List<SnapLine>> {
    val xs = mutableListOf<SnapLine>()
    val ys = mutableListOf<SnapLine>()
    val (gx, gy) = gridLines(p, s.grid)
    xs += gx.map { SnapLine(it, SnapKind.GRID) }
    ys += gy.map { SnapLine(it, SnapKind.GRID) }
    if (s.safeZones) {
        val zones = SafeZones.forProject(p)
        val slide = p.slideRect(0)
        zones.covered.forEach { r ->
            if (r.left > slide.left) xs += SnapLine(r.left, SnapKind.SAFE_ZONE)
            if (r.right < slide.right) xs += SnapLine(r.right, SnapKind.SAFE_ZONE)
            if (r.top > slide.top) ys += SnapLine(r.top, SnapKind.SAFE_ZONE)
            if (r.bottom < slide.bottom) ys += SnapLine(r.bottom, SnapKind.SAFE_ZONE)
        }
        zones.gridCrop?.let { c ->
            xs += listOf(SnapLine(c.left, SnapKind.SAFE_ZONE), SnapLine(c.right, SnapKind.SAFE_ZONE))
            ys += listOf(SnapLine(c.top, SnapKind.SAFE_ZONE), SnapLine(c.bottom, SnapKind.SAFE_ZONE))
        }
    }
    return xs to ys
}

/** A "nice" ruler step (1, 2 or 5 × 10ⁿ artboard px) at least [minScreenPx] apart on screen. */
fun rulerStep(zoom: Float, minScreenPx: Float): Float {
    var magnitude = 1f
    while (true) {
        for (m in floatArrayOf(1f, 2f, 5f)) {
            val step = m * magnitude
            if (step * zoom >= minScreenPx) return step
        }
        magnitude *= 10f
        if (magnitude > 1e6f) return magnitude
    }
}
