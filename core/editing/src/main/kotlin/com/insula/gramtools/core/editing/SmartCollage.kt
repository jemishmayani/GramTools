package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.CellArea
import com.insula.gramtools.core.model.CollageLayout
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import kotlin.math.abs
import kotlin.math.ln

/**
 * Smart collages: photos go where their shape fits (portrait photos in tall cells, landscape in
 * wide ones), layouts are ranked by how much of your photos stays visible, Shuffle steps through
 * the best ones, and seamless collages run across carousel slides.
 */
object SmartCollage {
    private fun aspect(a: Asset) = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 1f
    private fun aspect(s: Size) = if (s.width > 0f && s.height > 0f) s.width / s.height else 1f

    /** Share of a photo still visible when it covers a cell (1 = nothing cropped). */
    fun kept(photoAspect: Float, cellAspect: Float): Float = minOf(photoAspect, cellAspect) / maxOf(photoAspect, cellAspect)

    /**
     * Which photo goes in which cell: the result's i-th entry is the photo index for cell i (or -1
     * for an empty cell). Photos with the most pronounced shapes choose first, each taking the free
     * cell that crops it least; ties keep the original order.
     */
    fun assign(photos: List<Asset>, cells: List<Size>): List<Int> {
        val result = MutableList(cells.size) { -1 }
        val free = cells.indices.toMutableSet()
        photos.indices.take(cells.size)
            .sortedByDescending { abs(ln(aspect(photos[it]))) }
            .forEach { pi ->
                val pa = aspect(photos[pi])
                val best = free.maxWithOrNull(compareBy<Int> { kept(pa, aspect(cells[it])) }.thenBy { -it }) ?: return@forEach // ties: the earlier cell
                result[best] = pi
                free -= best
            }
        return result
    }

    /** How well [layout] suits [photos] in a collage of [size] (average share of each photo kept, 0..1). */
    fun score(layout: CollageLayout, size: Size, photos: List<Asset>, gap: Float = 16f): Float {
        val probe = probe(layout, size, gap)
        val frames = layout.areas.indices.map { probe.cellFrame(it).let { r -> Size(r.width, r.height) } }
        val order = assign(photos, frames)
        val used = order.withIndex().filter { it.value >= 0 }
        if (used.isEmpty()) return 0f
        val fit = used.map { (cell, pi) -> kept(aspect(photos[pi]), aspect(frames[cell])) }.average().toFloat()
        // Empty cells or left-out photos make a layout a worse fit.
        val missing = abs(layout.areas.size - photos.size).toFloat() / maxOf(layout.areas.size, photos.size)
        return fit * (1f - missing)
    }

    private fun probe(layout: CollageLayout, size: Size, gap: Float) = CollageNode(
        id = "probe", size = size, transform = Transform(position = Animatable(Vec2.Zero)), layout = layout, gap = gap,
        cells = List(layout.areas.size) { ImageNode(id = "p$it", size = Size(1f, 1f), transform = Transform(position = Animatable(Vec2.Zero)), assetId = "") },
    )

    /** Layouts for these photos in a collage of [size], best first ([extra] adds e.g. seamless layouts). */
    fun rank(photos: List<Asset>, size: Size, extra: List<CollageLayoutChoice> = emptyList()): List<CollageLayoutChoice> {
        val n = photos.size.coerceIn(2, 9)
        val candidates = CollageLayouts.forPhotos(n) + extra.filter { it.photos == photos.size }
        return candidates.sortedByDescending { score(it.layout, size, photos) }
    }

    /** The photos (assets) in collage [c], in cell order, skipping empty cells. */
    fun photosIn(p: Project, c: CollageNode): List<Asset> = c.cells.mapNotNull { p.assets[it.assetId] }

    /**
     * Rearranges collage [id]'s photos so each sits in the cell that suits its shape (with its own
     * look, flip and adjustments), every photo covering its cell.
     */
    fun arrange(id: String) = Command { p ->
        val c = p.findNode(id) as? CollageNode ?: return@Command p
        val filled = c.cells.filter { p.assets.containsKey(it.assetId) }
        if (filled.size < 2) return@Command p
        val frames = c.cells.indices.map { c.cellFrame(it).let { r -> Size(r.width, r.height) } }
        val order = assign(filled.map { p.assets.getValue(it.assetId) }, frames)
        val empties = ArrayDeque(c.cells.filter { !p.assets.containsKey(it.assetId) })
        val cells = c.cells.indices.map { i ->
            val pi = order[i]
            if (pi < 0) return@map empties.removeFirstOrNull() ?: c.cells[i].copy(id = newId(), assetId = "", placeholder = true)
            val photo = filled[pi]
            val asset = p.assets.getValue(photo.assetId)
            photo.copy(crop = CropMath.cover(asset.width, asset.height, frames[i].width, frames[i].height))
        }
        p.updateNode(id) { (it as CollageNode).copy(cells = cells).withCellFrames() }
    }

    /** Collage [id] in [layout], its photos placed where they fit best. */
    fun relayout(id: String, layout: CollageLayout) = Command { p ->
        arrange(id).apply(CollageEdits.setLayout(id, layout).apply(p))
    }

    /** The next best layout for collage [id]'s photos after its current one (Shuffle). */
    fun next(p: Project, id: String): CollageLayout? {
        val c = p.findNode(id) as? CollageNode ?: return null
        val photos = photosIn(p, c).ifEmpty { return null }
        val ranked = rank(photos, c.size, SeamlessLayouts.forSize(c.size, p.slideSize.width.toFloat()))
            .map { it.layout }.distinctBy { it.id }
        if (ranked.isEmpty()) return null
        val at = ranked.indexOfFirst { it.id == c.layout.id }
        return ranked[(at + 1) % ranked.size]
    }

    /**
     * A new collage [id] of [photos] filling [size] at [center], in the best layout for them, each
     * photo in the cell that suits it.
     */
    fun create(id: String, center: Vec2, size: Size, photos: List<Asset>, gap: Float = 16f, extra: List<CollageLayoutChoice> = emptyList()) = Command { p ->
        val use = photos.take(maxOf(9, extra.maxOfOrNull { it.photos } ?: 0))
        val layout = rank(use, size, extra).firstOrNull()?.layout ?: CollageLayouts.forPhotos(2).first().layout
        val made = CollageEdits.create(id, center, size, layout, use.take(layout.areas.size), gap = gap).apply(p)
        arrange(id).apply(made)
    }

    /**
     * A seamless collage of [photos] across [slides] slides starting at slide [from] (slides are
     * added at the end if the carousel is too short): swiping reveals one continuous layout.
     */
    fun createAcross(id: String, from: Int, slides: Int, photos: List<Asset>) = Command { p ->
        var q = p
        while (q.slides.size < from + slides && q.slides.size < SlideEdits.MAX_SLIDES) q = SlideEdits.insert(q.slides.size, Slide(newId())).apply(q)
        val k = minOf(slides, q.slides.size - from).coerceAtLeast(1)
        val w = q.slideSize.width.toFloat()
        val h = q.slideSize.height.toFloat()
        val size = Size(k * w, h)
        val choices = SeamlessLayouts.forSlides(k)
        val best = choices.sortedByDescending { score(it.layout, size, photos) }.firstOrNull { it.photos <= photos.size }
            ?: choices.minByOrNull { it.photos } ?: return@Command p
        val made = CollageEdits.create(id, Vec2(from * w + k * w / 2f, h / 2f), size, best.layout, photos.take(best.photos), gap = w * 0.012f).apply(q)
        arrange(id).apply(made)
    }
}

/**
 * Layouts for collages that run across carousel slides, with cells that straddle the slide edges
 * so the carousel reads as one piece when swiped.
 */
object SeamlessLayouts {
    private fun c(c0: Int, r0: Int, c1: Int, r1: Int) = CellArea(c0, r0, c1, r1)

    /** Patterns for a collage [k] slides wide. */
    fun forSlides(k: Int): List<CollageLayoutChoice> {
        if (k < 2) return emptyList()
        val out = ArrayList<CollageLayoutChoice>()
        // Brick: one photo per slide on top; below, the same offset by half a slide, so photos cross every edge.
        run {
            val cols = (1 until 2 * k).map { it / (2f * k) }
            val top = (0 until k).map { c(2 * it, 0, 2 * it + 2, 1) }
            val bottom = listOf(c(0, 1, 1, 2)) + (0 until k - 1).map { c(2 * it + 1, 1, 2 * it + 3, 2) } + c(2 * k - 1, 1, 2 * k, 2)
            out += CollageLayoutChoice("Brick", CollageLayout("seamless-brick-$k", columns = cols, rows = listOf(0.5f), areas = top + bottom))
        }
        // Strip: one row of photos spaced evenly, so each slide edge cuts through a photo.
        run {
            val n = k + 1
            out += CollageLayoutChoice("Strip", CollageLayout("seamless-strip-$k", columns = (1 until n).map { it / n.toFloat() }, areas = (0 until n).map { c(it, 0, it + 1, 1) }))
        }
        // Hero: a big photo centered on each slide edge, two stacked photos between them.
        run {
            val quarter = 0.25f / k
            val lines = (1 until k).flatMap { b -> listOf(b / k.toFloat() - quarter, b / k.toFloat() + quarter) }
            val areas = ArrayList<CellArea>()
            // Regions: small (2 stacked) at even line indices, big at odd ones.
            for (region in 0..lines.size) {
                if (region % 2 == 0) {
                    areas += c(region, 0, region + 1, 1)
                    areas += c(region, 1, region + 1, 2)
                } else {
                    areas += c(region, 0, region + 1, 2)
                }
            }
            out += CollageLayoutChoice("Hero", CollageLayout("seamless-hero-$k", columns = lines, rows = listOf(0.5f), areas = areas))
        }
        return out
    }

    /** Seamless patterns for a collage of [size] on slides [slideWidth] wide (none for a one-slide collage). */
    fun forSize(size: Size, slideWidth: Float): List<CollageLayoutChoice> {
        val k = (size.width / slideWidth).let { kotlin.math.round(it).toInt() }
        return if (k >= 2 && abs(size.width - k * slideWidth) < slideWidth * 0.2f) forSlides(k) else emptyList()
    }

    /** How many slides a seamless collage of [photos] photos needs (about 2.5 photos per slide). */
    fun slidesFor(photos: Int): Int = ((photos + 1) / 2.5f).toInt().coerceIn(2, 5)
}
