package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project

/** Which slides of a carousel move, so a post can mix videos (the slides that do) with photos (the ones that don't). */
object SlideMotion {
    /** Top-level layers seen on slide [slide] at rest or at any of their keyframes. */
    private fun on(p: Project, slide: Int): List<Node> {
        val r = p.slideRect(slide)
        return p.layers.filter { n ->
            !n.hidden && (listOf(0L) + KeyframeEdits.times(n)).any { t ->
                val b = p.artboardBounds(n.id, t) ?: return@any false
                b.right > r.left + 1f && b.left < r.right - 1f
            }
        }
    }

    private fun Node.inside(): List<Node> = listOf(this) + when (this) {
        is GroupNode -> children.filter { !it.hidden }.flatMap { it.inside() }
        is CollageNode -> cells.flatMap { it.inside() }
        else -> emptyList()
    }

    /** When the last subtitle on slide [slide] is over; 0 without any (they're on the first slide). */
    private fun subtitlesEnd(p: Project, slide: Int): Long = p.subtitles?.takeIf { slide == 0 && !it.hidden }?.lines?.lastOrNull()?.endMs ?: 0L

    /** True when something on slide [slide] moves: a video, an animation, a keyframe, subtitles, or a layer that comes or goes. */
    fun moves(p: Project, slide: Int): Boolean =
        p.timeline.durationMs > 0L && (subtitlesEnd(p, slide) > 0L || on(p, slide).any { top ->
            top.inside().any { n -> (n as? ImageNode)?.isVideo == true || n.animation != null || KeyframeEdits.hasKeyframes(n) }
        })

    /**
     * How long slide [slide]'s own video needs to be: until its last clip, animation or keyframe is
     * done, so a five-second clip isn't followed by a still picture because another slide's video is
     * longer. Anything that keeps moving (a loop) needs the design's whole length.
     */
    fun lengthOf(p: Project, slide: Int): Long {
        val whole = p.timeline.durationMs
        val needed = on(p, slide).flatMap { it.inside() }.maxOfOrNull { n ->
            val a = n.animation
            val start = a?.startMs ?: 0L
            val clip = (n as? ImageNode)?.video
            val clipMs = (n as? ImageNode)?.let { p.assets[it.assetId]?.durationMs } ?: 0L
            when {
                a?.loop != null || a?.exit != null || clip?.loop == true -> a?.endMs ?: whole
                else -> maxOf(
                    a?.endMs ?: 0L,
                    a?.enter?.let { start + it.delayMs + it.durationMs + TimelineEdits.HOLD_MS } ?: 0L,
                    if (a != null && start > 0L) start + TimelineEdits.HOLD_MS else 0L,
                    if (clip != null) minOf(start + clip.playMs(clipMs.coerceAtLeast(1L)), a?.endMs ?: Long.MAX_VALUE) else 0L,
                    KeyframeEdits.times(n).maxOrNull()?.let { it + TimelineEdits.HOLD_MS / 2 } ?: 0L,
                )
            }
        } ?: whole
        return maxOf(needed, subtitlesEnd(p, slide)).coerceIn(minOf(AnimationEdits.MIN_LENGTH_MS, whole), whole)
    }
}
