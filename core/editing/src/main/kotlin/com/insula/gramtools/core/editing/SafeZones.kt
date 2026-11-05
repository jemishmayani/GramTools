package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Rect

/** Where Instagram's interface covers content, and the profile-grid crop (artboard pixels). */
data class SafeZoneLayout(val covered: List<Rect>, val gridCrop: Rect?)

/**
 * Safe-zone defaults. Published guidance varies, so every number lives here, expressed on the
 * 1080 × 1920 reference and scaled to the actual slide size. The editor's guides and resizing
 * (which keeps Story and Reel text out of them) share these numbers.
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

    /**
     * The part of a [kind] slide [w] × [h] that Instagram's buttons and captions leave clear: the
     * same zones as [forProject], the whole slide for posts.
     */
    fun clearArea(kind: ProjectKind, w: Float, h: Float): Rect = when (kind) {
        ProjectKind.STORY -> Rect(0f, h * STORY_TOP / REF_H, w, h - h * STORY_BOTTOM / REF_H)
        ProjectKind.REEL -> Rect(w * REEL_LEFT / REF_W, h * REEL_TOP / REF_H, w - w * REEL_RIGHT / REF_W, h - h * REEL_BOTTOM / REF_H)
        ProjectKind.POST, ProjectKind.CAROUSEL -> Rect(0f, 0f, w, h)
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
