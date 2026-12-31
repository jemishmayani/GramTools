package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.Edits.deepCopy
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.model.usedAssetIds

/**
 * Carousel slides (Phase 5): add, duplicate, delete and reorder slides, and move or copy layers
 * between them. A top-level layer belongs to the slide holding its center and travels with it.
 * Layers that reach across a slide edge (a panorama, a ribbon) are never deleted with a slide
 * and keep their place when slides are inserted or reordered around them. One command = one undo step.
 */
object SlideEdits {
    /** Instagram's current carousel maximum. */
    const val MAX_SLIDES = 20

    /** How far (fraction of the slide width) a layer may overhang its slide and still belong to it. */
    private const val OVERHANG = 0.02f

    /** The slide holding [id]'s center (top-level layers; nested ones use their top-level layer). */
    fun slideOf(p: Project, id: String): Int {
        val b = p.artboardBounds(id) ?: return 0
        return (b.centerX / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex)
    }

    /** True when top-level layer [id] reaches across a slide edge, so it belongs to no single slide. */
    fun spans(p: Project, id: String): Boolean {
        val b = p.artboardBounds(id) ?: return false
        val w = p.slideSize.width.toFloat()
        val home = slideOf(p, id)
        return b.left < home * w - OVERHANG * w || b.right > (home + 1) * w + OVERHANG * w
    }

    /** Top-level layers that reach across a slide edge (the slide strip warns before changing their slides). */
    fun spanningLayers(p: Project): List<String> = p.layers.map { it.id }.filter { spans(p, it) }

    /** [n] (a top-level layer) moved [dx] artboard pixels sideways. */
    private fun shifted(n: Node, dx: Float): Node =
        if (dx == 0f) n else com.insula.gramtools.core.editing.geometry.moved(n, com.insula.gramtools.core.editing.geometry.Affine.Identity, Vec2(dx, 0f))

    /** Slides > 1 make a post a carousel (stories and reels stay single). */
    private fun Project.withSlides(slides: List<Slide>): Project =
        copy(slides = slides, kind = if (slides.size > 1 && kind == ProjectKind.POST) ProjectKind.CAROUSEL else kind)

    /**
     * Maps each owned layer to its new slide with [newIndexOf] (old slide index → new index, or null
     * to delete it); spanning layers stay where they are.
     */
    private fun Project.remap(newIndexOf: (Int) -> Int?): Project {
        val w = slideSize.width.toFloat()
        val layers = layers.mapNotNull { n ->
            if (spans(this, n.id)) return@mapNotNull n
            val from = slideOf(this, n.id)
            val to = newIndexOf(from) ?: return@mapNotNull null
            shifted(n, (to - from) * w)
        }
        return copy(layers = layers)
    }

    /** A blank slide at [index] (0 = first; slides.size = last). Nothing happens at [MAX_SLIDES]. */
    fun insert(index: Int, slide: Slide = Slide(newId())) = Command { p ->
        if (p.slides.size >= MAX_SLIDES) return@Command p
        val at = index.coerceIn(0, p.slides.size)
        val moved = p.remap { i -> if (i >= at) i + 1 else i }
        moved.withSlides(p.slides.toMutableList().also { it.add(at, slide) })
    }

    /** A copy of slide [index] right after it: its background and its own layers (new ids). */
    fun duplicate(index: Int, newSlideId: String = newId()) = Command { p ->
        if (p.slides.size >= MAX_SLIDES || index !in p.slides.indices) return@Command p
        val w = p.slideSize.width.toFloat()
        val owned = p.layers.filter { !spans(p, it.id) && slideOf(p, it.id) == index }
        val opened = insert(index + 1, p.slides[index].copy(id = newSlideId)).apply(p)
        val copies = owned.map { shifted(it.deepCopy(newId()), w) }
        // Copies go right above the topmost original, keeping their stacking among themselves.
        val topIndex = opened.layers.indexOfLast { n -> owned.any { it.id == n.id } }
        opened.copy(layers = opened.layers.toMutableList().also { it.addAll(topIndex + 1, copies) })
    }

    /** Removes slide [index] and the layers that belong to it; later slides close the gap. The last slide can't go. */
    fun delete(index: Int) = Command { p ->
        if (p.slides.size <= 1 || index !in p.slides.indices) return@Command p
        val moved = p.remap { i -> when { i == index -> null; i > index -> i - 1; else -> i } }
        moved.withSlides(p.slides.filterIndexed { i, _ -> i != index })
    }

    /** Moves slide [from] to position [to], its layers with it. */
    fun move(from: Int, to: Int) = Command { p ->
        if (from !in p.slides.indices || to !in p.slides.indices || from == to) return@Command p
        val order = p.slides.indices.toMutableList().also { it.add(to, it.removeAt(from)) } // order[new] = old
        val newIndexOfOld = IntArray(order.size).also { a -> order.forEachIndexed { new, old -> a[old] = new } }
        p.remap { i -> newIndexOfOld[i] }.withSlides(order.map { p.slides[it] })
    }

    /** Moves top-level layers [ids] to slide [target], keeping their place on the slide. */
    fun moveToSlide(ids: Collection<String>, target: Int) = Command { p ->
        if (target !in p.slides.indices) return@Command p
        val w = p.slideSize.width.toFloat()
        ids.fold(p) { acc, id ->
            if (acc.layers.none { it.id == id }) return@fold acc
            val dx = (target - slideOf(acc, id)) * w
            acc.updateNode(id) { shifted(it, dx) }
        }
    }

    /**
     * Pastes copies of [nodes] (copied from slide [fromSlide]) onto slide [target], at the same
     * place on that slide, on top. [newIds] are the copies' ids (same order) so they can be selected.
     */
    fun paste(nodes: List<Node>, fromSlide: Int, target: Int, newIds: List<String>) = Command { p ->
        require(nodes.size == newIds.size) { "One new id per pasted layer" }
        if (target !in p.slides.indices) return@Command p
        val dx = (target - fromSlide) * p.slideSize.width.toFloat()
        p.copy(layers = p.layers + nodes.zip(newIds).map { (n, id) -> shifted(n.deepCopy(id), dx) })
    }

    /** Slide [index]'s own background, or null to show the shared one again. */
    fun setSlideBackground(index: Int, fill: Fill?) = Command { p ->
        if (index !in p.slides.indices) return@Command p
        p.copy(slides = p.slides.mapIndexed { i, s -> if (i == index) s.copy(background = fill) else s })
    }

    /**
     * The layers of [p]'s slide [index], placed as if on a first slide of [into] size: moved to the
     * left edge, and when sizes differ, scaled to fit and centered (inside one group, so the design
     * keeps its proportions). Layers across slide edges are left out.
     */
    fun layersOfSlide(p: Project, index: Int, into: PixelSize): List<Node> {
        if (index !in p.slides.indices) return emptyList()
        val w = p.slideSize.width.toFloat()
        val h = p.slideSize.height.toFloat()
        val own = p.layers.filter { !spans(p, it.id) && slideOf(p, it.id) == index }.map { shifted(it, -index * w) }
        if (own.isEmpty() || (into.width == p.slideSize.width && into.height == p.slideSize.height)) return own
        val k = minOf(into.width / w, into.height / h)
        return listOf(
            com.insula.gramtools.core.model.GroupNode(
                id = newId(), name = "Slide design", size = com.insula.gramtools.core.model.Size(w, h),
                transform = com.insula.gramtools.core.model.Transform(
                    position = com.insula.gramtools.core.model.Animatable(Vec2(into.width / 2f, into.height / 2f)),
                    scale = com.insula.gramtools.core.model.Animatable(Vec2(k, k)),
                ),
                children = own,
            ),
        )
    }

    /** The files [slide] and its [layers], taken from [design], need: every photo, the one behind them and the uncut ones. */
    fun assetsOf(design: Project, slide: Slide, layers: List<Node>): Map<String, Asset> {
        val used = design.copy(slides = listOf(slide), layers = layers, background = Fill.Solid(Color.White), audio = emptyList(), voice = emptyList()).usedAssetIds()
        return design.assets.filterKeys { it in used }
    }

    /**
     * A new slide at [index] holding copies of [layers] (placed as on a first slide; fresh ids) and
     * the photos they use. Nothing happens at [MAX_SLIDES].
     */
    fun insertWith(index: Int, slide: Slide, layers: List<Node>, assets: Map<String, Asset> = emptyMap()) = Command { p ->
        if (p.slides.size >= MAX_SLIDES) return@Command p
        val at = index.coerceIn(0, p.slides.size)
        val opened = insert(at, slide).apply(p)
        val dx = at * p.slideSize.width.toFloat()
        opened.copy(layers = opened.layers + layers.map { shifted(it.deepCopy(newId()), dx) }, assets = opened.assets + assets)
    }

    /** One background for every slide: the shared one, with every slide's own background cleared. */
    fun setAllBackgrounds(fill: Fill) = Command { p ->
        p.copy(background = fill, slides = p.slides.map { it.copy(background = null) })
    }
}
