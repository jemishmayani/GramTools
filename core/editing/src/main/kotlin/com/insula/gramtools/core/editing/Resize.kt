package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.boundsOf
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.editing.geometry.corners
import com.insula.gramtools.core.editing.geometry.localToParent
import com.insula.gramtools.core.editing.geometry.shiftedBy
import com.insula.gramtools.core.editing.geometry.withCommon
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PinEdge
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Resizing a design into another format (Phase 8). A design and a new slide size give a new design;
 * the original is never changed. Each top-level layer finds its place by what it is and where it
 * sits, and a pin set on it always wins:
 *
 * - photos, clips and shapes covering the slide fill the new one (photos re-cover from the middle
 *   of what was shown);
 * - items near an edge or corner keep their distance from it, scaled; the rest keep their place
 *   across and down the slide;
 * - text keeps its share of the width and is re-wrapped at a size kept readable (70–130% of the
 *   change in the slide's shorter side); text left overlapping is stacked with its old gaps and,
 *   only if it must, made smaller;
 * - on Stories and Reels, text and small items keep out of where Instagram's buttons go.
 *
 * Layers across slide edges (seamless carousels) are placed on the whole strip instead of a slide.
 */
object Resize {
    /** Something worth a look in a resized design. */
    enum class Concern {
        /** Text ended up noticeably smaller than it was (below [NOTICEABLY_SMALLER]). */
        TEXT_SMALLER,
        /** Text had to go below [MIN_TEXT] to fit at all. */
        TOO_SMALL,
        /** Text still overlaps other text it didn't before. */
        TEXT_OVERLAPS,
        /** A photo or clip now shows much less of itself. */
        PHOTO_CROPPED,
    }

    data class Note(val layerId: String, val concern: Concern)

    class Result(val project: Project, val notes: List<Note>) {
        val needsALook: Boolean get() = notes.isNotEmpty()
    }

    /** Text size limits as a share of its first size. */
    const val MIN_TEXT = 0.7f
    const val MAX_TEXT = 1.3f
    const val NOTICEABLY_SMALLER = 0.85f
    /** Below [MIN_TEXT] only when nothing else fits; never below this. */
    private const val LAST_RESORT = 0.5f
    /** Share of the slide a layer must cover to count as its background. */
    private const val FULL_BLEED = 0.9f
    /** Within this share of the slide from an edge, an item belongs to that edge. */
    private const val NEAR_EDGE = 0.12f
    /** Items smaller than this share of the slide (logos, buttons, marks) keep out of the safe zones too. */
    private const val SMALL_ITEM = 0.12f
    /** A photo now showing less than this share of what it showed is worth a look. */
    private const val CROPPED = 0.6f
    private const val TOLERANCE = 1f

    /** The format [p] is in, or null for a custom size. */
    fun formatOf(p: Project): CanvasFormat? = CanvasFormat.entries.firstOrNull { f ->
        f.size == p.slideSize && when (p.kind) {
            ProjectKind.STORY, ProjectKind.REEL -> f.kind == p.kind
            ProjectKind.POST, ProjectKind.CAROUSEL -> f.kind == ProjectKind.POST
        }
    }

    /** What kind of design [p] becomes in [format]: a carousel stays a carousel in a post size. */
    fun kindFor(p: Project, format: CanvasFormat): ProjectKind =
        if (format.kind == ProjectKind.POST && p.slides.size > 1) ProjectKind.CAROUSEL else format.kind

    fun to(p: Project, format: CanvasFormat, measure: TextHeight): Result = to(p, format.size, kindFor(p, format), measure)

    fun to(p: Project, size: PixelSize, kind: ProjectKind, measure: TextHeight): Result {
        if (size == p.slideSize && kind == p.kind) return Result(p, emptyList())
        return Job(p, size, kind, measure).run()
    }

    /** [resized] as a design of its own, made from [original] (a new [id], [name] and dates). */
    fun asCopy(original: Project, resized: Project, id: String, name: String, now: Long): Project =
        resized.copy(id = id, name = name, createdAt = now, updatedAt = now, resizedFrom = original.id)

    /** A short name for [f] in buttons and new designs' names. */
    fun label(f: CanvasFormat): String = when (f) {
        CanvasFormat.SQUARE -> "Square"
        CanvasFormat.PORTRAIT -> "Portrait 4:5"
        CanvasFormat.PORTRAIT_3_4 -> "Portrait 3:4"
        CanvasFormat.LANDSCAPE -> "Landscape"
        CanvasFormat.STORY -> "Story"
        CanvasFormat.REEL -> "Reel"
    }

    /**
     * Each slide of [p] as a design of its own (same kind, one slide): what's on that slide moved
     * onto the first, including its part of anything reaching across slide edges.
     */
    fun slidesApart(p: Project): List<Project> {
        val w = p.slideSize.width.toFloat()
        val h = p.slideSize.height.toFloat()
        return p.slides.mapIndexed { i, slide ->
            val frame = Rect(i * w, 0f, (i + 1) * w, h)
            p.copy(
                slides = listOf(slide.copy(background = slide.background ?: p.background)),
                layers = p.layers.filter { boundsOf(it).overlaps(frame, 0f) }.map { it.movedBy(-i * w, 0f) },
                // Subtitles are on the first slide.
                subtitles = p.subtitles.takeIf { i == 0 },
            )
        }
    }

    /** Every slide of carousel [p] as a post of its own, in order. */
    fun postsOf(p: Project): List<Project> = slidesApart(p).map { it.copy(kind = ProjectKind.POST) }

    /**
     * One carousel from [posts] (the same slide size), their slides in order with everything on
     * them (fresh layer ids, so nothing clashes), their photos and the first one's music. Null when
     * there are fewer than two, the sizes differ, or there'd be more slides than a carousel holds.
     */
    fun joined(posts: List<Project>, id: String, name: String, now: Long): Project? {
        if (posts.size < 2) return null
        val size = posts.first().slideSize
        if (posts.any { it.slideSize != size }) return null
        val slides = posts.flatMap { post -> post.slides.map { it.copy(id = newId(), background = it.background ?: post.background) } }
        if (slides.size > SlideEdits.MAX_SLIDES) return null
        var offset = 0
        val layers = posts.flatMap { post ->
            val dx = offset * size.width.toFloat()
            offset += post.slides.size
            post.layers.map { with(Edits) { it.deepCopy(newId()) }.movedBy(dx, 0f) }
        }
        val first = posts.first()
        return first.copy(
            id = id, name = name, createdAt = now, updatedAt = now, kind = ProjectKind.CAROUSEL,
            slides = slides, layers = layers,
            assets = posts.fold(emptyMap()) { acc, post -> acc + post.assets },
            timeline = first.timeline.copy(durationMs = posts.maxOf { it.timeline.durationMs }),
            palette = posts.fold(emptyMap()) { acc, post -> post.palette + acc },
            coverMs = 0L, resizedFrom = null, subtitles = null,
            caption = posts.map { it.caption.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n\n"),
        )
    }

    /** A layer's box on the artboard at rest (the start of the design), rotation included. */
    internal fun boundsOf(n: Node): Rect = boundsOf(n.corners(n.localToParent(0L)))

    /** The slide top-level layer [n] belongs to at rest, or null when it reaches across slide edges. */
    internal fun homeSlide(p: Project, n: Node): Int? {
        val b = boundsOf(n)
        val w = p.slideSize.width.toFloat()
        val home = (b.centerX / w).toInt().coerceIn(0, p.slides.lastIndex)
        val spans = p.slides.size > 1 && (b.left < home * w - OVERHANG * w || b.right > (home + 1) * w + OVERHANG * w)
        return if (spans) null else home
    }

    internal fun Rect.overlaps(o: Rect, by: Float = TOLERANCE): Boolean =
        min(right, o.right) - max(left, o.left) > by && min(bottom, o.bottom) - max(top, o.top) > by

    internal fun Rect.inside(o: Rect, by: Float = TOLERANCE): Boolean =
        left >= o.left - by && top >= o.top - by && right <= o.right + by && bottom <= o.bottom + by

    private class Job(val p: Project, val size: PixelSize, val kind: ProjectKind, val measure: TextHeight) {
        val w = p.slideSize.width.toFloat()
        val h = p.slideSize.height.toFloat()
        val w2 = size.width.toFloat()
        val h2 = size.height.toFloat()
        /** The change in the slide's shorter side. */
        val k = min(w2, h2) / min(w, h)
        val textK = k.coerceIn(MIN_TEXT, MAX_TEXT)
        val clear = SafeZones.clearArea(kind, w2, h2)
        val notes = mutableListOf<Note>()

        /** Where a layer was ([old]) and the frame it's placed in: its slide, or the whole strip. */
        inner class Spot(val node: Node, val old: Rect, val slide: Int?) {
            val frameOld: Rect = if (slide == null) Rect(0f, 0f, w * p.slides.size, h) else Rect(slide * w, 0f, (slide + 1) * w, h)
            val frameNew: Rect = if (slide == null) Rect(0f, 0f, w2 * p.slides.size, h2) else Rect(slide * w2, 0f, (slide + 1) * w2, h2)
            val clearNew: Rect = Rect(frameNew.left + clear.left, clear.top, frameNew.right - (w2 - clear.right), clear.bottom)
            val inside: Boolean = old.inside(frameOld)
        }

        fun spotOf(n: Node): Spot = Spot(n, boundsOf(n), homeSlide(p, n))

        fun run(): Result {
            val spots = p.layers.map(::spotOf)
            val placed = spots.associate { it.node.id to place(it, textK) }.toMutableMap()
            // Text on each slide (and on the strip): stack what overlaps, shrink only if it must.
            spots.filter { it.node is TextNode && it.inside }.groupBy { it.slide }.values.forEach { group ->
                fitText(group).forEach { (id, n) -> placed[id] = n }
            }
            spots.filter { it.node is TextNode }.forEach { s ->
                val before = (s.node as TextNode).style.size
                val after = (placed[s.node.id] as? TextNode)?.style?.size ?: before
                if (after < before * NOTICEABLY_SMALLER - 0.01f && notes.none { it.layerId == s.node.id }) notes += Note(s.node.id, Concern.TEXT_SMALLER)
            }
            val project = p.copy(slideSize = size, kind = kind, layers = p.layers.map { placed.getValue(it.id) }, subtitles = p.subtitles?.let { SubtitleEdits.scaled(it, k) })
            return Result(project, notes.distinct())
        }

        /** [s]'s layer in the new format, text at [textScale] of its size. */
        fun place(s: Spot, textScale: Float): Node {
            val n = s.node
            val r = s.old
            val fo = s.frameOld
            val fn = s.frameNew
            val pin = n.pin
            val rotated = abs(n.transform.rotation.value) > 0.5f
            val isText = n is TextNode
            if (!isText && n !is GroupNode && !rotated && pin == null && coverage(r, fo) >= FULL_BLEED) {
                // A background: fill the new frame, keeping any bleed past its edges in proportion.
                val sx = fn.width / fo.width
                val sy = fn.height / fo.height
                val box = Rect(fn.left + (r.left - fo.left) * sx, fn.top + (r.top - fo.top) * sy, fn.left + (r.right - fo.left) * sx, fn.top + (r.bottom - fo.top) * sy)
                val filled = n.scaledBy(k).withBox(box.width, box.height)
                if (n is ImageNode && filled is ImageNode && filled.crop.width * filled.crop.height < n.crop.width * n.crop.height * CROPPED) notes += Note(n.id, Concern.PHOTO_CROPPED)
                val b = boundsOf(filled)
                return filled.movedBy(box.left - b.left, box.top - b.top)
            }
            var scale = when {
                pin?.scale == false -> 1f
                isText -> textScale
                else -> k
            }
            // Something that fitted on its slide still fits.
            if (!isText && s.inside && r.width > 0f && r.height > 0f) scale = min(scale, min(fn.width / r.width, fn.height / r.height))
            var m = n.scaledBy(scale)
            val hEdge = pin?.horizontal ?: PinEdge.AUTO
            val vEdge = pin?.vertical ?: PinEdge.AUTO
            val line = n is ShapeNode && n.shape == ShapeType.RECT && !rotated && isThin(r, fo)
            if (m is TextNode) {
                // The same share of the width (within what's clear of the buttons), re-wrapped.
                val sx = m.transform.scale.value.x.takeIf { it > 0f } ?: 1f
                val share = (n.size.width * fn.width / fo.width).coerceAtMost(s.clearNew.width / sx)
                m = TextEdits.remeasured(m.copy(size = Size(share, m.size.height)), measure)
            } else {
                if (hEdge == PinEdge.STRETCH || (line && r.width >= r.height)) m = m.withBox(r.width * fn.width / fo.width, boundsOf(m).height)
                if (vEdge == PinEdge.STRETCH || (line && r.height > r.width)) m = m.withBox(boundsOf(m).width, r.height * fn.height / fo.height)
            }
            val b = boundsOf(m)
            var left = fn.left + along(hEdge, r.left - fo.left, fo.right - r.right, r.centerX - fo.left, fo.width, fn.width, b.width)
            var top = fn.top + along(vEdge, r.top - fo.top, fo.bottom - r.bottom, r.centerY - fo.top, fo.height, fn.height, b.height)
            if (s.inside) {
                // Logos, buttons and marks (small both ways) keep clear of the buttons like text does.
                val small = !isText && r.width < 0.3f * fo.width && r.height < 0.3f * fo.height && r.width * r.height < SMALL_ITEM * fo.width * fo.height
                val area = if (isText || small) s.clearNew else fn
                left = within(left, b.width, area.left, area.right, fn.left, fn.right)
                top = within(top, b.height, area.top, area.bottom, fn.top, fn.bottom)
            }
            return m.movedBy(left - b.left, top - b.top)
        }

        /**
         * Where a box [size] long starts along one direction of a new frame [newSpan] long, from
         * where it was in the old one: its gap to the [start] or [end] edge, or its [center].
         */
        fun along(edge: PinEdge, start: Float, end: Float, center: Float, oldSpan: Float, newSpan: Float, size: Float): Float {
            val resolved = if (edge != PinEdge.AUTO) edge else {
                val nearStart = start <= NEAR_EDGE * oldSpan
                val nearEnd = end <= NEAR_EDGE * oldSpan
                when {
                    nearStart && !nearEnd -> PinEdge.START
                    nearEnd && !nearStart -> PinEdge.END
                    else -> PinEdge.CENTER
                }
            }
            return when (resolved) {
                PinEdge.START -> start * k
                PinEdge.END -> newSpan - end * k - size
                PinEdge.STRETCH -> start / oldSpan * newSpan
                PinEdge.CENTER, PinEdge.AUTO -> center / oldSpan * newSpan - size / 2f
            }
        }

        /**
         * The text of one slide placed at one size, stacked where it now overlaps; the size steps
         * down (to [MIN_TEXT], then only if nothing else fits to [LAST_RESORT]) until it all fits
         * in the clear area.
         */
        fun fitText(group: List<Spot>): Map<String, Node> {
            val order = group.sortedWith(compareBy({ it.old.top }, { it.old.left }))
            val area = order.first().clearNew
            val steps = (listOf(1f, 0.92f, 0.85f, 0.78f, 0.7f).map { (textK * it).coerceAtLeast(MIN_TEXT) } + listOf(0.65f, 0.6f, 0.55f, LAST_RESORT))
                .filter { it <= textK }.distinct()
            for (scale in steps) {
                val stacked = stack(order, scale)
                if (stacked.values.all { boundsOf(it).bottom <= area.bottom + TOLERANCE }) {
                    if (scale < MIN_TEXT - 0.001f) order.forEach { notes += Note(it.node.id, Concern.TOO_SMALL) }
                    return stacked
                }
            }
            // Nothing fits: keep the smallest try, each text inside the clear area, and say where text overlaps.
            val kept = order.associate { s -> s.node.id to place(s, steps.last()) }
            order.forEach { notes += Note(it.node.id, Concern.TOO_SMALL) }
            for ((i, a) in order.withIndex()) for (b in order.drop(i + 1)) {
                if (!a.old.overlaps(b.old) && boundsOf(kept.getValue(a.node.id)).overlaps(boundsOf(kept.getValue(b.node.id)))) {
                    notes += Note(b.node.id, Concern.TEXT_OVERLAPS)
                }
            }
            return kept
        }

        /** Each text placed at [scale], then moved down below earlier text it now overlaps (it didn't before), keeping the old gap. */
        fun stack(order: List<Spot>, scale: Float): Map<String, Node> {
            val done = LinkedHashMap<String, Node>()
            for (s in order) {
                var n = place(s, scale)
                var moved = true
                var guard = 0
                while (moved && guard++ < order.size) {
                    moved = false
                    for (prev in order) {
                        val pn = done[prev.node.id] ?: continue
                        val a = boundsOf(n)
                        val b = boundsOf(pn)
                        if (s.old.overlaps(prev.old) || !a.overlaps(b)) continue
                        val gap = max(0f, s.old.top - prev.old.bottom) * k
                        n = n.movedBy(0f, b.bottom + gap - a.top)
                        moved = true
                    }
                }
                done[s.node.id] = n
            }
            return done
        }

        fun coverage(r: Rect, f: Rect): Float {
            val iw = min(r.right, f.right) - max(r.left, f.left)
            val ih = min(r.bottom, f.bottom) - max(r.top, f.top)
            return if (iw <= 0f || ih <= 0f) 0f else iw * ih / (f.width * f.height)
        }

        /** A thin divider: a few pixels thick and much longer than that. */
        fun isThin(r: Rect, f: Rect): Boolean {
            val thick = min(r.width, r.height)
            val long = max(r.width, r.height)
            return thick <= max(12f, 0.012f * min(f.width, f.height)) && long >= 6f * thick
        }

        /**
         * [start] moved so a box [size] long sits within [lo]..[hi]; when it's longer than that, as
         * close as it can within the frame [frameLo]..[frameHi] (centered when it's longer than that too).
         */
        fun within(start: Float, size: Float, lo: Float, hi: Float, frameLo: Float, frameHi: Float): Float = when {
            size <= hi - lo -> start.coerceIn(lo, hi - size)
            size <= frameHi - frameLo -> (lo + (hi - lo - size) / 2f).coerceIn(frameLo, frameHi - size)
            else -> frameLo + (frameHi - frameLo - size) / 2f
        }
    }

    private const val OVERHANG = 0.02f
}

/** [this] moved by [dx], [dy] on the artboard (keyframes too). */
internal fun Node.movedBy(dx: Float, dy: Float): Node =
    if (dx == 0f && dy == 0f) this else withCommon(transform = transform.copy(position = transform.position.shiftedBy(Vec2(dx, dy))))

/**
 * [k] times bigger: its box and every size in its look (text, outlines, shadows, corners, gaps,
 * keyframed moves); its position stays.
 */
fun Node.scaledBy(k: Float): Node {
    if (abs(k - 1f) < 1e-4f) return this
    val base = transform.position.value
    val t = transform.copy(
        position = transform.position.copy(
            keyframes = transform.position.keyframes.map { it.copy(value = Vec2(base.x + (it.value.x - base.x) * k, base.y + (it.value.y - base.y) * k)) },
        ),
    )
    val sized = Size(size.width * k, size.height * k)
    return when (this) {
        is ShapeNode -> copy(
            size = sized, transform = t, cornerRadius = cornerRadius * k, border = border?.scaled(k), shadow = shadow?.scaled(k),
            arrow = arrow?.let { it.copy(thickness = it.thickness * k) },
        )
        is ImageNode -> scaledImage(k, sized, t)
        is TextNode -> copy(
            size = sized, transform = t, style = style.scaled(k),
            marks = marks.map { it.copy(padX = it.padX * k, padY = it.padY * k, offsetX = it.offsetX * k, offsetY = it.offsetY * k, cornerRadius = it.cornerRadius * k) },
        )
        // A group keeps its children's layout and grows as one.
        is GroupNode -> copy(transform = t.copy(scale = t.scale.times(k)))
        is CollageNode -> CollageEdits.relaid(
            this,
            copy(
                size = sized, transform = t, gap = gap * k, margin = margin * k, cornerRadius = cornerRadius * k,
                cellBorder = cellBorder?.scaled(k), cellShadow = cellShadow?.scaled(k),
                cells = cells.map { it.scaledImage(k, Size(it.size.width * k, it.size.height * k), it.transform) },
            ),
        )
    }
}

private fun ImageNode.scaledImage(k: Float, sized: Size, t: com.insula.gramtools.core.model.Transform) = copy(
    size = sized, transform = t, cornerRadius = cornerRadius * k, border = border?.scaled(k), shadow = shadow?.scaled(k),
    blur = blur?.let { it.copy(amount = it.amount * k) },
)

/**
 * [this] with its box [width] × [height] on the artboard (it isn't rotated): shapes and photos
 * change size (photos re-cover it from the middle of what they showed), text changes its wrap
 * width, collages re-flow, groups stretch. Its position stays.
 */
internal fun Node.withBox(width: Float, height: Float): Node {
    val sx = transform.scale.value.x.takeIf { abs(it) > 1e-4f } ?: 1f
    val sy = transform.scale.value.y.takeIf { abs(it) > 1e-4f } ?: 1f
    val local = Size((width / sx).coerceAtLeast(1f), (height / sy).coerceAtLeast(1f))
    return when (this) {
        is ShapeNode -> copy(size = local)
        is ImageNode -> copy(size = local, crop = CollageEdits.refitCrop(crop, size, local))
        is TextNode -> copy(size = Size(local.width, size.height))
        is CollageNode -> CollageEdits.resized(this, local)
        is GroupNode -> copy(
            transform = transform.copy(
                scale = transform.scale.copy(value = Vec2(transform.scale.value.x * local.width / size.width.coerceAtLeast(1f), transform.scale.value.y * local.height / size.height.coerceAtLeast(1f))),
            ),
        )
    }
}

private fun Animatable<Vec2>.times(k: Float) =
    Animatable(Vec2(value.x * k, value.y * k), keyframes.map { it.copy(value = Vec2(it.value.x * k, it.value.y * k)) })

private fun Border.scaled(k: Float) = copy(width = width * k)

private fun Shadow.scaled(k: Float) = copy(blur = blur * k, offset = Vec2(offset.x * k, offset.y * k))

/** This text style [k] times bigger: its size, outline, shadow, box padding and corners. */
fun TypeStyle.scaled(k: Float): TypeStyle {
    if (abs(k - 1f) < 0.001f) return this
    return copy(
        size = size * k,
        stroke = stroke?.scaled(k),
        shadow = shadow?.scaled(k),
        background = background?.let { b ->
            b.copy(
                padding = b.padding * k, cornerRadius = b.cornerRadius * k,
                paddingLeft = b.paddingLeft?.times(k), paddingTop = b.paddingTop?.times(k),
                paddingRight = b.paddingRight?.times(k), paddingBottom = b.paddingBottom?.times(k),
            )
        },
        highlight = highlight?.let { it.copy(padding = it.padding * k) },
    )
}
