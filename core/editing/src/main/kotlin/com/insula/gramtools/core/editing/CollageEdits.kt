package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.CollageLayout
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import kotlin.math.sqrt

/**
 * Collage commands. Every change keeps each cell's photo undistorted: when a cell's frame changes
 * shape its crop is refitted (keeping zoom and center), and a photo placed in a new cell covers it.
 */
object CollageEdits {
    /** A divider never brings a cell below this share of the collage's inner width or height. */
    const val MIN_CELL_FRACTION = 0.06f

    private fun emptyCell() = ImageNode(
        id = newId(), name = "Photo spot", assetId = "", size = Size(1f, 1f),
        transform = Transform(position = Animatable(Vec2.Zero)), placeholder = true,
    )

    /**
     * [photo] showing [asset], cropped to cover a [frame]-sized cell. A video plays there as a clip
     * that loops (so shorter clips keep playing until the longest ends); a photo has no clip.
     */
    private fun filled(photo: ImageNode, asset: Asset, frame: Size) = photo.copy(
        assetId = asset.id, placeholder = false, cutFrom = null, crop = CropMath.cover(asset.width, asset.height, frame.width, frame.height),
        video = if (asset.type == com.insula.gramtools.core.model.AssetType.VIDEO) com.insula.gramtools.core.model.VideoClip(loop = true) else null,
    )

    /**
     * Only one clip in collage [id] plays its sound (the first that has it on), so clips side by side
     * don't talk over each other; the design gets long enough for the longest clip.
     */
    internal fun Project.oneSound(id: String): Project {
        var heard = false
        val q = updateCollage(id) { c ->
            c.copy(cells = c.cells.map { cell ->
                val clip = cell.video ?: return@map cell
                when {
                    clip.muted -> cell
                    !heard && assets[cell.assetId]?.hasAudio != false -> { heard = true; cell }
                    else -> cell.copy(video = clip.copy(muted = true))
                }
            })
        }
        return with(VideoEdits) { q.longEnoughForClips() }
    }

    /**
     * A new collage [id] of [size] centered at [center], in [layout], with [photos] in the first
     * cells (the rest are photo spots), on top of the design.
     */
    fun create(id: String, center: Vec2, size: Size, layout: CollageLayout, photos: List<Asset> = emptyList(), gap: Float = 16f, margin: Float = 0f) = Command { p ->
        val blank = CollageNode(
            id = id, size = size, transform = Transform(position = Animatable(center)), layout = layout, gap = gap, margin = margin,
            cells = List(layout.areas.size) { emptyCell() },
        )
        val cells = blank.cells.mapIndexed { i, c ->
            val asset = photos.getOrNull(i) ?: return@mapIndexed c
            val f = blank.cellFrame(i)
            filled(c, asset, Size(f.width, f.height))
        }
        p.copy(layers = p.layers + blank.copy(cells = cells).withCellFrames(), assets = p.assets + photos.associateBy { it.id }).oneSound(id)
    }

    private fun Project.updateCollage(id: String, change: (CollageNode) -> CollageNode): Project =
        updateNode(id) { (it as? CollageNode)?.let(change) ?: it }

    /** A new arrangement; photos stay in order, extra cells become photo spots, and each photo covers its new cell. */
    fun setLayout(id: String, layout: CollageLayout) = Command { p ->
        p.updateCollage(id) { c ->
            val cells = List(layout.areas.size) { i -> c.cells.getOrNull(i) ?: emptyCell() }
            val next = c.copy(layout = layout, cells = cells)
            next.copy(cells = next.cells.mapIndexed { i, cell ->
                val asset = p.assets[cell.assetId] ?: return@mapIndexed cell
                val f = next.cellFrame(i)
                cell.copy(crop = CropMath.cover(asset.width, asset.height, f.width, f.height))
            }).withCellFrames()
        }
    }

    /** Gaps between cells, the margin around them and their corners; null leaves one as it is. */
    fun setSpacing(id: String, gap: Float? = null, margin: Float? = null, corner: Float? = null) = Command { p ->
        p.updateCollage(id) { c ->
            val maxMargin = minOf(c.size.width, c.size.height) / 3f
            relaid(c, c.copy(
                gap = gap?.coerceIn(0f, minOf(c.size.width, c.size.height) / 4f) ?: c.gap,
                margin = margin?.coerceIn(0f, maxMargin) ?: c.margin,
                cornerRadius = corner?.coerceAtLeast(0f) ?: c.cornerRadius,
            ))
        }
    }

    fun setBackground(id: String, fill: Fill?) = Command { p -> p.updateCollage(id) { it.copy(background = fill) } }

    /**
     * Moves a divider: inner line [line] (0-based among [CollageLayout.columns] when [vertical],
     * else among its rows) to [fraction] of the inner area, kept between its neighbours so no cell
     * gets too small. Cells on both sides re-flow.
     */
    fun moveDivider(id: String, vertical: Boolean, line: Int, fraction: Float) = Command { p ->
        p.updateCollage(id) { c ->
            val lines = if (vertical) c.layout.columns else c.layout.rows
            if (line !in lines.indices) return@updateCollage c
            val low = (lines.getOrNull(line - 1) ?: 0f) + MIN_CELL_FRACTION
            val high = (lines.getOrNull(line + 1) ?: 1f) - MIN_CELL_FRACTION
            if (low > high) return@updateCollage c
            val moved = lines.toMutableList().also { it[line] = fraction.coerceIn(low, high) }
            relaid(c, c.copy(layout = if (vertical) c.layout.copy(columns = moved) else c.layout.copy(rows = moved)))
        }
    }

    /** Swaps the photos (with their looks) of cells [a] and [b] of collage [id]; each covers its new cell. */
    fun swap(id: String, a: Int, b: Int) = Command { p ->
        p.updateCollage(id) { c ->
            if (a == b || a !in c.cells.indices || b !in c.cells.indices) return@updateCollage c
            val cells = c.cells.toMutableList()
            val ca = cells[a]
            cells[a] = cells[b]
            cells[b] = ca
            val next = c.copy(cells = cells)
            next.copy(cells = next.cells.mapIndexed { i, cell ->
                if (i != a && i != b) return@mapIndexed cell
                val asset = p.assets[cell.assetId] ?: return@mapIndexed cell
                val f = next.cellFrame(i)
                cell.copy(crop = CropMath.cover(asset.width, asset.height, f.width, f.height))
            }).withCellFrames()
        }
    }

    /**
     * Moves the photo in cell [from] to cell [to]: into it if it's empty (the first cell becomes a
     * photo spot), or trading places with the photo there. Works within one collage or between
     * two; each photo covers its new cell and keeps its look.
     */
    fun exchange(from: String, to: String) = Command { p ->
        if (from == to) return@Command p
        val a = p.collageOf(from) ?: return@Command p
        val b = p.collageOf(to) ?: return@Command p
        val i = a.cells.indexOfFirst { it.id == from }
        val j = b.cells.indexOfFirst { it.id == to }
        if (i < 0 || j < 0) return@Command p
        if (a.id == b.id) return@Command swap(a.id, i, j).apply(p)
        val cellA = a.cells[i]
        val cellB = b.cells[j]
        fun fitted(c: CollageNode, index: Int, cell: ImageNode): CollageNode {
            val placed = c.copy(cells = c.cells.toMutableList().also { it[index] = cell })
            val asset = p.assets[cell.assetId] ?: return placed.withCellFrames()
            val f = placed.cellFrame(index)
            return placed.copy(cells = placed.cells.toMutableList().also { it[index] = cell.copy(crop = CropMath.cover(asset.width, asset.height, f.width, f.height)) }).withCellFrames()
        }
        p.updateCollage(a.id) { fitted(it, i, cellB) }.updateCollage(b.id) { fitted(it, j, cellA) }
    }

    /**
     * Puts [photos] into collage [id]: empty cells first, each photo in the empty cell that suits
     * its shape; any more replace the other cells from the start.
     */
    fun fill(id: String, photos: List<Asset>) = Command { p ->
        val c = p.findNode(id) as? CollageNode ?: return@Command p
        val cells = c.cells.toMutableList()
        val empties = c.cells.indices.filter { c.cells[it].assetId.isEmpty() || !p.assets.containsKey(c.cells[it].assetId) }
        val frames = c.cells.indices.map { c.cellFrame(it).let { r -> Size(r.width, r.height) } }
        val order = SmartCollage.assign(photos, empties.map { frames[it] })
        val placed = HashSet<Int>()
        order.forEachIndexed { k, pi ->
            if (pi < 0) return@forEachIndexed
            val i = empties[k]
            cells[i] = filled(cells[i], photos[pi], frames[i])
            placed += pi
        }
        val rest = photos.indices.filter { it !in placed }
        val others = c.cells.indices.filter { it !in empties }
        rest.zip(others).forEach { (pi, i) -> cells[i] = filled(cells[i], photos[pi], frames[i]) }
        p.copy(assets = p.assets + photos.associateBy { it.id }).updateCollage(id) { it.copy(cells = cells).withCellFrames() }.oneSound(id)
    }

    /** Photo [cellId] fills its cell again, centered (undoes zooming and moving it). */
    fun recenter(cellId: String) = Command { p ->
        p.updateNode(cellId) { n ->
            val img = n as? ImageNode ?: return@updateNode n
            val asset = p.assets[img.assetId] ?: return@updateNode n
            img.copy(crop = CropMath.cover(asset.width, asset.height, img.size.width, img.size.height))
        }
    }

    /**
     * Turns collage [id] into separate photos in the same places (empty cells become photo spots),
     * with its background as a shape behind them, grouped no longer.
     */
    fun ungroup(id: String) = Command { p ->
        val c = p.findNode(id) as? CollageNode ?: return@Command p
        val photos = c.cells.indices.map { c.cellForDrawing(it) }
        val behind = c.background?.let { bg ->
            listOf(ShapeNode(id = newId(), name = "Collage background", size = c.size, transform = Transform(position = Animatable(Vec2(c.size.width / 2f, c.size.height / 2f))), fill = bg))
        }.orEmpty()
        val group = GroupNode(id = c.id, name = c.name, size = c.size, transform = c.transform, opacity = c.opacity, blend = c.blend, children = behind + photos)
        Edits.ungroup(id).apply(p.updateNode(id) { group })
    }

    /** [node] at a new [size]: cells re-flow, gaps stay even, and each photo still covers its cell. */
    fun resized(node: CollageNode, size: Size): CollageNode =
        relaid(node, node.copy(size = Size(size.width.coerceAtLeast(MIN_SIDE), size.height.coerceAtLeast(MIN_SIDE))))

    /**
     * [after] (same cells as [before], new layout, size, gap or margin) with each photo's crop
     * refitted from its old frame to its new one, and every cell's frame stored.
     */
    fun relaid(before: CollageNode, after: CollageNode): CollageNode {
        val cells = after.cells.mapIndexed { i, photo ->
            if (photo.assetId.isEmpty() || i >= before.cells.size || before.cells[i].id != photo.id) return@mapIndexed photo
            val old = before.cellFrame(i)
            val new = after.cellFrame(i)
            photo.copy(crop = refitCrop(photo.crop, Size(old.width, old.height), Size(new.width, new.height)))
        }
        return after.copy(cells = cells).withCellFrames()
    }

    /**
     * The crop for a frame that changed from [from] to [to], keeping the photo's zoom (the crop's
     * area) and center. The photo's own proportions follow from the old crop matching the old
     * frame, so no pixel size is needed. The result stays inside the photo.
     */
    fun refitCrop(crop: ImageCrop, from: Size, to: Size): ImageCrop {
        if (from.width <= 0f || from.height <= 0f || to.width <= 0f || to.height <= 0f) return crop
        val w = crop.right - crop.left
        val h = crop.bottom - crop.top
        if (w <= 0f || h <= 0f) return crop
        val oldAspect = from.width / from.height
        val newAspect = to.width / to.height
        if (kotlin.math.abs(oldAspect - newAspect) < 1e-4f) return crop
        // Crop width:height in photo fractions must change by the frame's change in proportions.
        val ratio = (w / h) * (newAspect / oldAspect)
        val area = w * h
        var nw = sqrt(area * ratio)
        var nh = sqrt(area / ratio)
        // Too big for the photo in one direction: shrink both to fit (zooms in a little).
        val over = maxOf(nw, nh, 1f)
        if (over > 1f) {
            nw /= over
            nh /= over
        }
        val cx = ((crop.left + crop.right) / 2f).coerceIn(nw / 2f, 1f - nw / 2f)
        val cy = ((crop.top + crop.bottom) / 2f).coerceIn(nh / 2f, 1f - nh / 2f)
        return ImageCrop(
            (cx - nw / 2f).coerceIn(0f, 1f),
            (cy - nh / 2f).coerceIn(0f, 1f),
            (cx + nw / 2f).coerceIn(0f, 1f),
            (cy + nh / 2f).coerceIn(0f, 1f),
        )
    }

    private const val MIN_SIDE = 8f
}
