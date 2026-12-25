package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode

/**
 * Which of the editor's tools already do something: to the selected layers, or to the design when
 * nothing is selected. The toolbar marks them, so it's plain what a one-tap maker (Photos to Reel,
 * say) or a template has set, and where to change it. Tools go by the name on their button.
 */
object ToolsInUse {
    fun of(p: Project, ids: Collection<String>): Set<String> {
        val nodes = ids.mapNotNull { p.findNode(it) }
        return if (nodes.isEmpty()) inDesign(p) else nodes.flatMapTo(HashSet()) { onLayer(p, it) }
    }

    private fun inDesign(p: Project): Set<String> = buildSet {
        if (p.layers.any { moves(it) || KeyframeEdits.hasKeyframes(it) }) add("Animate")
        if (p.audio.any { !it.silent }) add("Music")
        if (p.voice.any { !it.silent }) add("Voice")
        if (p.subtitles?.let { !it.hidden && it.lines.isNotEmpty() } == true) add("Subtitles")
    }

    private fun moves(n: Node): Boolean = n.animation?.let { it.enter != null || it.exit != null || it.loop != null } == true

    /** On screen for only a part of the design. */
    private fun timed(a: LayerAnimation?): Boolean = a != null && (a.startMs > 0L || a.endMs != null)

    private fun onLayer(p: Project, n: Node): Set<String> = buildSet {
        val keyed = KeyframeEdits.hasKeyframes(n)
        if (moves(n) || keyed) add("Animate")
        if (keyed) add("Keyframe")
        if (timed(n.animation)) add("Length")
        if (n.pin != null) add("Pin")
        if (n.opacity.value < 1f) add("Opacity")
        when (n) {
            is ImageNode -> {
                // In a collage the crop comes from the layout.
                if (n.crop != ImageCrop.Full && p.layers.any { it.id == n.id }) add("Crop")
                if (n.flipX) add("Flip")
                if (n.flipY) add("Flip vertically")
                if (n.mask != MaskShape.RECT) add("Mask")
                if (n.cornerRadius > 0f) add("Corners")
                if (n.filter != null) add("Filters")
                if (!n.adjust.isNeutralColor) add("Adjust")
                if (n.blur != null) add("Blur")
                if (n.border != null) add("Border")
                if (n.shadow != null) add("Shadow")
                if (n.look != null) add("Looks")
                if (n.cutFrom != null) add("Remove background")
                if (n.transition != null) add("Transition")
                n.video?.let { v ->
                    if (v.trimStartMs > 0L || v.trimEndMs != null) add("Trim")
                    if (v.speed != 1f || v.muted || v.volume != 1f || v.loop || v.fadeInMs > 0L || v.fadeOutMs > 0L) add("Speed & sound")
                }
            }
            is ShapeNode -> {
                if (n.cornerRadius > 0f) add("Corners")
                if (n.border != null) add("Border")
                if (n.shadow != null) add("Shadow")
                if (n.look != null) add("Looks")
            }
            is TextNode -> {
                if (n.style.stroke != null) add("Outline")
                if (n.style.shadow != null) add("Shadow")
                if (n.style.curve != 0f) add("Curve")
                if (n.style.highlight != null || n.marks.isNotEmpty()) add("Highlight")
                if (n.formats.isNotEmpty()) add("Format")
                n.style.background?.let { box ->
                    add("Box fill")
                    if (box.border != null) add("Box border")
                    if (box.shadow != null) add("Box shadow")
                }
            }
            else -> Unit
        }
    }
}
