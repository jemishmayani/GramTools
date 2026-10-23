package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.editing.geometry.pathTo
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Vec2

/** What a layer sits on, and keeping text readable on it. */
object Legibility {
    /** Empty photo spots read as this light grey. */
    private val SPOT = Color.fromHex("#FFE6E6EA")

    /**
     * The color behind the middle of layer [id] (the layers under it, else its slide's background),
     * or null when a photo is behind it (its colors aren't known here).
     */
    fun behind(p: Project, id: String): Color? {
        val b = p.artboardBounds(id) ?: return null
        val point = Vec2(b.centerX, b.centerY)
        val top = p.pathTo(id)?.firstOrNull() ?: return null
        val below = p.layers.takeWhile { it.id != top.id }
        val c = colorAt(p, below.asReversed(), point)
        if (c == PHOTO) return null
        return c ?: slideBackground(p, point.x)
    }

    /** The background of the slide at artboard x (its own, else the shared one); null for a photo background. */
    fun slideBackground(p: Project, x: Float): Color? {
        val i = (x / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex)
        return ColorTheory.average(p.slides[i].background ?: p.background)
    }

    private fun inside(p: Project, n: Node, point: Vec2): Boolean {
        val local = p.localToArtboard(n.id)?.invert()?.map(point) ?: return false
        if (local.x < 0f || local.y < 0f || local.x > n.size.width || local.y > n.size.height) return false
        if (n is ShapeNode && n.shape == ShapeType.ELLIPSE) {
            val dx = (local.x / n.size.width - 0.5f) * 2f
            val dy = (local.y / n.size.height - 0.5f) * 2f
            return dx * dx + dy * dy <= 1f
        }
        return true
    }

    /** The topmost known color at [point] among [frontToBack], or null if a photo or nothing is there. */
    private fun colorAt(p: Project, frontToBack: List<Node>, point: Vec2): Color? {
        for (n in frontToBack) {
            if (n.hidden || n.opacity.value < 0.5f || !inside(p, n, point)) continue
            when (n) {
                is ShapeNode -> if (n.shape != ShapeType.ARROW && !ColorTheory.seeThrough(n.fill)) return ColorTheory.average(n.fill)
                is ImageNode -> return if (n.assetId.isEmpty() || !p.assets.containsKey(n.assetId)) SPOT else PHOTO
                is TextNode -> n.style.background?.let { bg -> return ColorTheory.average(bg.paint) ?: bg.color }
                is GroupNode -> colorAt(p, n.children.asReversed(), point)?.let { return it }
                is CollageNode -> {
                    if (n.laidOutCells().any { inside(p, it, point) }) return PHOTO
                    n.background?.let { bg -> ColorTheory.average(bg)?.let { return it } }
                }
            }
        }
        return null
    }

    /** Stands for "a photo is here" (unknown colors); never returned to callers. */
    private val PHOTO = Color(0x01020304)

    /** What text [t] is read against: its own box, else what's behind it (null when unknown, e.g. a photo). */
    fun textBackdrop(p: Project, t: TextNode): Color? {
        t.style.background?.let { bg -> return ColorTheory.average(bg.paint) ?: bg.color }
        return behind(p, t.id)
    }

    /** Large text (headings) may use the lower contrast target. */
    fun target(t: TextNode): Float =
        if (t.style.size * t.transform.scale.value.x >= 48f) ColorTheory.READABLE_LARGE else ColorTheory.READABLE

    /** True when text [t] is readable on what's behind it (or when that can't be known). */
    fun isReadable(p: Project, t: TextNode): Boolean {
        val fill = ColorTheory.average(t.style.fill) ?: return true
        val back = textBackdrop(p, t) ?: return true
        return ColorTheory.contrast(fill, back) >= target(t) - 0.05f
    }

    /**
     * Every solid-colored text that can't be read on what's behind it gets the most fitting
     * readable color: one of the design's own palette roles if one reads, else the closest
     * readable version of its color.
     */
    fun ensureReadable(p: Project): Project {
        fun texts(nodes: List<Node>): List<TextNode> = nodes.flatMap {
            when (it) {
                is TextNode -> listOf(it)
                is GroupNode -> texts(it.children)
                else -> emptyList()
            }
        }
        return texts(p.layers).fold(p) { acc, t ->
            val fill = t.style.fill as? Fill.Solid ?: return@fold acc
            val back = textBackdrop(acc, t) ?: return@fold acc
            val goal = target(t)
            if (ColorTheory.contrast(fill.color, back) >= goal) return@fold acc
            val roles = listOf(ColorRole.TEXT, ColorRole.BACKGROUND, ColorRole.PRIMARY, ColorRole.SECONDARY, ColorRole.ACCENT)
            val choice = roles.mapNotNull { r -> acc.palette[r]?.let { r to it } }
                .filter { (_, c) -> ColorTheory.contrast(c, back) >= goal }
                .maxByOrNull { (_, c) -> ColorTheory.contrast(c, back) }
            val next = choice?.let { (r, c) -> Fill.Solid(c, role = r) }
                ?: Fill.Solid(ColorTheory.readable(fill.color, back, goal), role = null)
            acc.updateNode(t.id) { (it as TextNode).copy(style = it.style.copy(fill = next)) }
        }
    }
}
