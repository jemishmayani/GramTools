package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.SnapKind
import com.insula.gramtools.core.editing.SnapLine
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Rect

enum class GridMode { OFF, THIRDS, FINE }

/** Editor overlay toggles. Session state, not part of the project. */
data class GuideSettings(
    val grid: GridMode = GridMode.OFF,
    val rulers: Boolean = false,
    val safeZones: Boolean = false,
)

/** Where Instagram's interface covers content, and the profile-grid crop (artboard pixels). */
data class SafeZoneLayout(val covered: List<Rect>, val gridCrop: Rect?)

/**
 * Safe-zone defaults. Published guidance varies, so every number lives here, expressed on the
 * 1080 × 1920 reference and scaled to the actual slide size.
 */
object SafeZones {
    private const val REF_W = 1080f
    private const val REF_H = 1920f
    const val STORY_TOP = 250f
    const val STORY_BOTTOM = 250f
    const val REEL_TOP = 250f
    const val REEL_BOTTOM = 400f
    const val REEL_RIGHT = 120f
    const val REEL_LEFT = 60f
    /** The profile grid shows posts cropped to 3:4. */
    const val GRID_ASPECT = 3f / 4f

    fun forProject(p: Project): SafeZoneLayout {
        val slide = p.slideRect(0)
        val w = slide.width
        val h = slide.height
        val covered = when (p.kind) {
            ProjectKind.STORY -> listOf(
                Rect(0f, 0f, w, h * STORY_TOP / REF_H),
                Rect(0f, h - h * STORY_BOTTOM / REF_H, w, h),
            )
            ProjectKind.REEL -> listOf(
                Rect(0f, 0f, w, h * REEL_TOP / REF_H),
                Rect(0f, h - h * REEL_BOTTOM / REF_H, w, h),
                Rect(w - w * REEL_RIGHT / REF_W, 0f, w, h),
                Rect(0f, 0f, w * REEL_LEFT / REF_W, h),
            )
            ProjectKind.POST, ProjectKind.CAROUSEL -> emptyList()
        }
        return SafeZoneLayout(covered, gridCrop(slide))
    }

    /** Centered 3:4 crop of the first slide; null when the slide already is 3:4. */
    fun gridCrop(slide: Rect): Rect? {
        val aspect = slide.width / slide.height
        if (kotlin.math.abs(aspect - GRID_ASPECT) < 0.005f) return null
        return if (aspect > GRID_ASPECT) {
            val cw = slide.height * GRID_ASPECT
            val left = slide.left + (slide.width - cw) / 2f
            Rect(left, slide.top, left + cw, slide.bottom)
        } else {
            val ch = slide.width / GRID_ASPECT
            val top = slide.top + (slide.height - ch) / 2f
            Rect(slide.left, top, slide.right, top + ch)
        }
    }
}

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
