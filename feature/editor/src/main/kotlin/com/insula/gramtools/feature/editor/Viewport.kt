package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Vec2
import kotlin.math.max
import kotlin.math.min

/**
 * Maps artboard pixels to screen pixels: screen = artboard × zoom + pan.
 * Editor-only state: never saved in the project.
 */
data class Viewport(val zoom: Float, val panX: Float, val panY: Float) {

    fun toScreen(p: Vec2) = Vec2(p.x * zoom + panX, p.y * zoom + panY)

    fun toArtboard(p: Vec2) = Vec2((p.x - panX) / zoom, (p.y - panY) / zoom)

    /** Pans by a screen-pixel delta. */
    fun panBy(dx: Float, dy: Float) = copy(panX = panX + dx, panY = panY + dy)

    /** Zooms by [factor], keeping the artboard point under [focus] (screen pixels) in place. */
    fun zoomAround(focus: Vec2, factor: Float): Viewport {
        val newZoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val anchor = toArtboard(focus)
        return Viewport(newZoom, focus.x - anchor.x * newZoom, focus.y - anchor.y * newZoom)
    }

    /** The part of the artboard visible in a [viewWidth]×[viewHeight] view, clipped to [artboard]. */
    fun visibleRegion(viewWidth: Float, viewHeight: Float, artboard: Rect): Rect? {
        val tl = toArtboard(Vec2(0f, 0f))
        val br = toArtboard(Vec2(viewWidth, viewHeight))
        val r = Rect(max(tl.x, artboard.left), max(tl.y, artboard.top), min(br.x, artboard.right), min(br.y, artboard.bottom))
        return if (r.width > 0f && r.height > 0f) r else null
    }

    companion object {
        /** Low enough to fit a 20-slide carousel on a phone. */
        const val MIN_ZOOM = 0.01f
        const val MAX_ZOOM = 8f

        /** Fits the whole artboard into the view with [margin] screen pixels around it. */
        fun fit(artboardWidth: Float, artboardHeight: Float, viewWidth: Float, viewHeight: Float, margin: Float): Viewport {
            val zoom = min((viewWidth - 2 * margin) / artboardWidth, (viewHeight - 2 * margin) / artboardHeight)
                .coerceIn(MIN_ZOOM, MAX_ZOOM)
            return Viewport(zoom, (viewWidth - artboardWidth * zoom) / 2f, (viewHeight - artboardHeight * zoom) / 2f)
        }

        /** Fits [rect] (artboard pixels) into the view with [margin] screen pixels around it. */
        fun fitRect(rect: Rect, viewWidth: Float, viewHeight: Float, margin: Float): Viewport {
            val zoom = min((viewWidth - 2 * margin) / rect.width, (viewHeight - 2 * margin) / rect.height)
                .coerceIn(MIN_ZOOM, MAX_ZOOM)
            val cx = (rect.left + rect.right) / 2f
            val cy = (rect.top + rect.bottom) / 2f
            return Viewport(zoom, viewWidth / 2f - cx * zoom, viewHeight / 2f - cy * zoom)
        }

        /** 100%: one artboard pixel per screen pixel, keeping the artboard point under [focus] in place. */
        fun actualSize(current: Viewport, focus: Vec2): Viewport = current.zoomAround(focus, 1f / current.zoom)
    }
}
