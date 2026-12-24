package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.VideoEdits.longEnoughForClips
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.removeNodes
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.updateSiblingsOf
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.VideoClip

/**
 * Clips one after another, like a simple video editor. A slide's "run" is its top-level video
 * layers in playing order. Adding, deleting, moving and trimming a clip in a run moves everything
 * that comes after it on that slide, so no gap or overlap is left; the design's length follows.
 */
object ClipRuns {
    /** A video's own shape, as large as fits inside [area] (nothing cropped). */
    fun fitted(asset: Asset, area: Rect): Size {
        val w = asset.width.coerceAtLeast(1).toFloat()
        val h = asset.height.coerceAtLeast(1).toFloat()
        val k = minOf(area.width / w, area.height / h)
        return Size(w * k, h * k)
    }

    internal fun start(n: Node): Long = n.animation?.startMs ?: 0L

    private fun clipMs(p: Project, n: ImageNode): Long? = p.assets[n.assetId]?.durationMs?.coerceAtLeast(1L)

    /** When video layer [n] stops: its window's end, else its clip's end (a looping clip: the design's end). */
    fun end(p: Project, n: ImageNode): Long {
        n.animation?.endMs?.let { return it }
        val clip = n.video ?: return p.timeline.durationMs
        if (clip.loop) return p.timeline.durationMs.coerceAtLeast(start(n) + 1L)
        val ms = clipMs(p, n) ?: return p.timeline.durationMs.coerceAtLeast(start(n) + 1L)
        return start(n) + clip.playMs(ms)
    }

    internal fun slideOf(p: Project, id: String) = SlideEdits.slideOf(p, id)

    /** The top-level video layers on [slide], in playing order. */
    fun run(p: Project, slide: Int): List<ImageNode> = p.layers
        .filterIsInstance<ImageNode>()
        .filter { it.isVideo && !SlideEdits.spans(p, it.id) && slideOf(p, it.id) == slide }
        .sortedWith(compareBy({ start(it) }, { end(p, it) }))

    /** True when top-level video layer [id] can be edited as part of a run. */
    fun inRun(p: Project, id: String): Boolean = p.layers.any { it.id == id && it is ImageNode && it.isVideo }

    private fun window(startMs: Long, endMs: Long?): LayerAnimation? =
        LayerAnimation(startMs = startMs, endMs = endMs).takeUnless { it.isEmpty }

    /** [n]'s window moved to [startMs]..[endMs], keeping its motions. */
    internal fun Node.timed(startMs: Long, endMs: Long?): Node {
        val a = animation ?: return withAnimation(window(startMs, endMs))
        return withAnimation(a.copy(startMs = startMs, endMs = endMs).takeUnless { it.isEmpty })
    }

    /** Layers that come in over the end of the one before them (a crossfade) overlap it by up to this. */
    internal const val MAX_OVERLAP_MS = 1_000L

    /**
     * Where what follows layer [id] (on screen from [startMs] to [endMs]) begins. Normally that's its
     * end; when the next layer of its kind already comes in over its last moments (photos fading
     * into each other in a Reel), it's where that one starts, so the two stay together when time is
     * added or taken away here. A title over a cut between two clips doesn't move the cut.
     */
    internal fun joinAfter(p: Project, id: String, startMs: Long, endMs: Long): Long {
        val n = p.layers.firstOrNull { it.id == id } ?: return endMs
        val slide = slideOf(p, id)
        val alike = p.layers.filter { it.id != id && it::class == n::class && it.animation != null && !SlideEdits.spans(p, it.id) && slideOf(p, it.id) == slide }
        if (alike.any { start(it) in endMs..endMs + VideoEdits.MIN_PART_MS / 2 }) return endMs
        val earliest = endMs - minOf(MAX_OVERLAP_MS, (endMs - startMs) / 2)
        return alike.filter { start(it) in earliest until endMs && (it.animation?.endMs ?: Long.MAX_VALUE) > endMs }
            .minOfOrNull { start(it) } ?: endMs
    }

    /** True when something on [id]'s slide starts at or after [fromMs]. */
    internal fun followedAt(p: Project, id: String, fromMs: Long): Boolean {
        val slide = slideOf(p, id)
        return p.layers.any { it.id != id && it.animation != null && start(it) >= fromMs && !SlideEdits.spans(p, it.id) && slideOf(p, it.id) == slide }
    }

    /**
     * Moves every top-level layer on [slide] (but [except]) that starts at or after [fromMs] by
     * [byMs]; one that is on screen across [fromMs] gets longer or shorter by the same. When time is
     * taken away, a layer that started inside the part removed starts where that part was.
     */
    internal fun shift(p: Project, slide: Int, fromMs: Long, byMs: Long, except: Set<String>): Project {
        if (byMs == 0L) return p
        val ids = p.layers.filter { it.id !in except && it.animation != null && !SlideEdits.spans(p, it.id) && slideOf(p, it.id) == slide }.map { it.id }
        return ids.fold(p) { acc, id ->
            acc.updateNode(id) { n ->
                val a = n.animation ?: return@updateNode n
                val e = a.endMs
                when {
                    a.startMs >= fromMs -> {
                        val s = (a.startMs + byMs).coerceAtLeast(0L)
                        n.timed(s, e?.let { (it + byMs).coerceAtLeast(s + VideoEdits.MIN_PART_MS) })
                    }
                    e == null || e > fromMs -> {
                        val s = if (byMs < 0L) a.startMs.coerceAtMost((fromMs + byMs).coerceAtLeast(0L)) else a.startMs
                        n.timed(s, e?.let { (it + byMs).coerceAtLeast(s + VideoEdits.MIN_PART_MS) })
                    }
                    else -> n
                }
            }
        }
    }

    internal fun Project.withLength(ms: Long): Project =
        copy(timeline = timeline.copy(durationMs = ms.coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)))

    /**
     * The end of every edit that moves layers in time: the design is long enough for all of them to
     * show, whichever slide they're on (a layer that holds to the design's end gets at least
     * [TimelineEdits.HOLD_MS], unless it's in [asShortAsAsked]), and at the longest a design can be,
     * layers past the end are kept inside it. So no layer is ever left where it can't be seen.
     */
    internal fun Project.settled(asShortAsAsked: Set<String> = emptySet()): Project {
        if (timeline.durationMs <= 0L) return this
        val needed = layers.maxOfOrNull { n ->
            val a = n.animation
            when {
                a == null -> 0L
                a.endMs != null -> a.endMs!!
                n is ImageNode && n.video?.loop == false -> a.startMs + VideoEdits.MIN_PART_MS
                n.id in asShortAsAsked -> a.startMs + VideoEdits.MIN_PART_MS
                else -> a.startMs + TimelineEdits.HOLD_MS
            }
        } ?: 0L
        val len = maxOf(timeline.durationMs, needed).coerceAtMost(AnimationEdits.MAX_LENGTH_MS)
        fun pastEnd(n: Node): Boolean = n.animation?.let { it.startMs > len - VideoEdits.MIN_PART_MS || (it.endMs ?: 0L) > len } == true || when (n) {
            is GroupNode -> n.children.any(::pastEnd)
            is CollageNode -> n.cells.any(::pastEnd)
            else -> false
        }
        return when {
            layers.any(::pastEnd) -> with(AnimationEdits) { keptWithin(len) }
            len != timeline.durationMs -> copy(timeline = timeline.copy(durationMs = len))
            else -> this
        }
    }

    /** The run's last clip, when it reaches the design's end, holds its last frame to the end (no window end). */
    private fun Project.lastHolds(slide: Int): Project {
        val last = run(this, slide).lastOrNull() ?: return this
        val a = last.animation ?: return this
        val e = a.endMs ?: return this
        if (last.video?.loop == true || e < timeline.durationMs) return this
        return updateNode(last.id) { it.timed(a.startMs, null) }
    }

    /** Clips that ran to the design's end are given their own end, so new clips can follow them. */
    private fun Project.endsMadeExplicit(clips: List<ImageNode>): Project = clips.fold(this) { acc, n ->
        if (n.animation?.endMs != null) acc else acc.updateNode(n.id) { it.timed(start(n), end(this, n)) }
    }

    /**
     * New video layers [ids] of [assets] on [slide], each at its own shape fitted to [area] and
     * centred, playing one after another after the slide's last clip (from 0 s on a slide without
     * clips). The design gets long enough for all of them.
     */
    fun add(assets: List<Asset>, area: Rect, ids: List<String>, slide: Int) = Command { p ->
        require(assets.size == ids.size) { "One id per clip" }
        if (assets.isEmpty()) return@Command p
        val existing = run(p, slide)
        var t = existing.maxOfOrNull { end(p, it) } ?: 0L
        val nodes = assets.zip(ids).map { (a, id) ->
            val play = VideoClip().playMs(a.durationMs.coerceAtLeast(1L))
            val node = ImageNode(
                id = id, name = "Video", size = fitted(a, area),
                transform = Transform(position = Animatable(Vec2((area.left + area.right) / 2f, (area.top + area.bottom) / 2f))),
                assetId = a.id,
                video = VideoClip(),
                animation = window(t, t + play),
            )
            t += play
            node
        }
        val q = p.copy(assets = p.assets + assets.associateBy { it.id }).endsMadeExplicit(existing)
        val longer = if (t > q.timeline.durationMs) q.withLength(t) else q
        longer.copy(layers = longer.layers + nodes).longEnoughForClips().lastHolds(slide).settled()
    }

    /**
     * How many of the clips just added as [ids] don't play to their end, because the design would
     * be longer than [AnimationEdits.MAX_LENGTH_MS]: cut off at the design's end, or not in it at all.
     */
    fun cutByLimit(p: Project, ids: Collection<String>): Int = ids.count { id ->
        val n = p.findNode(id) as? ImageNode ?: return@count false
        val clip = n.video ?: return@count false
        if (clip.loop) return@count false
        val wants = clip.playMs(clipMs(p, n) ?: return@count false)
        val gets = (n.animation?.endMs ?: p.timeline.durationMs).coerceAtMost(p.timeline.durationMs) - start(n)
        p.timeline.durationMs >= AnimationEdits.MAX_LENGTH_MS && gets < wants - VideoEdits.MIN_PART_MS
    }

    /**
     * New clips [ids] of [assets] play right after video layer [afterId], in its frame (size, place
     * and look), each picture filling the frame. Everything after it moves later; the design gets longer.
     */
    fun addAfter(afterId: String, assets: List<Asset>, ids: List<String>) = Command { p ->
        require(assets.size == ids.size) { "One id per clip" }
        val after = p.layers.firstOrNull { it.id == afterId } as? ImageNode ?: return@Command p
        val clip = after.video ?: return@Command p
        if (assets.isEmpty()) return@Command p
        val slide = slideOf(p, afterId)
        val s = end(p, after)
        val plays = assets.map { VideoClip().playMs(it.durationMs.coerceAtLeast(1L)) }
        val total = plays.sum()
        var q = p.copy(assets = p.assets + assets.associateBy { it.id })
        q = shift(q, slide, s, total, setOf(afterId))
        q = q.updateNode(afterId) { it.timed(start(after), s) }
        var t = s
        val nodes = assets.zip(ids).mapIndexed { i, (a, id) ->
            val node = after.copy(
                id = id, name = "Video", assetId = a.id, placeholder = false, transition = null, cutFrom = null,
                crop = CropMath.cover(a.width, a.height, after.size.width, after.size.height),
                video = VideoClip(volume = clip.volume, muted = clip.muted),
                animation = window(t, t + plays[i]),
            )
            t += plays[i]
            node
        }
        q = q.updateSiblingsOf(afterId) { siblings ->
            val at = siblings.indexOfFirst { it.id == afterId }
            siblings.toMutableList().also { it.addAll(at + 1, nodes) }
        }
        q.withLength(p.timeline.durationMs + total).longEnoughForClips().lastHolds(slide).settled()
    }

    /**
     * Removes video layer [id] and moves everything that started after it earlier by its length,
     * so no gap is left; the design gets shorter by the same.
     */
    fun delete(id: String) = Command { p ->
        val n = p.layers.firstOrNull { it.id == id } as? ImageNode ?: return@Command p
        if (!n.isVideo) return@Command p
        val slide = slideOf(p, id)
        val s = start(n)
        val e = end(p, n).coerceAtMost(p.timeline.durationMs)
        val next = joinAfter(p, id, s, e)
        val gap = (next - s).coerceAtLeast(0L)
        val q = shift(p.removeNodes(setOf(id)), slide, next, -gap, emptySet())
        q.withLength(p.timeline.durationMs - gap).longEnoughForClips().settled().lastHolds(slide)
    }

    /** Swaps video layer [id] with the clip before it ([by] = -1) or after it (+1) in its run. */
    fun move(id: String, by: Int) = Command { p ->
        val n = p.layers.firstOrNull { it.id == id } as? ImageNode ?: return@Command p
        val slide = slideOf(p, id)
        val run = run(p, slide)
        val i = run.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in run.indices || n.video == null) return@Command p
        val a = run[minOf(i, j)]
        val b = run[maxOf(i, j)]
        val aS = start(a)
        val aLen = end(p, a) - aS
        val bLen = end(p, b) - start(b)
        val gap = (start(b) - end(p, a)).coerceAtLeast(0L)
        val bS = aS
        val newAS = bS + bLen + gap
        p.updateNode(b.id) { it.timed(bS, bS + bLen) }
            .updateNode(a.id) { it.timed(newAS, newAS + aLen) }
            .lastHolds(slide).settled()
    }

    /**
     * Sets the part of video layer [id]'s clip that plays ([fromMs]..[toMs] of the file; null = its
     * end). A clip in a run gets shorter or longer, and what follows moves with it.
     */
    fun trim(id: String, fromMs: Long, toMs: Long?) = Command { p ->
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        val ms = clipMs(p, n) ?: return@Command p
        val to = toMs?.takeIf { it < ms }
        if ((to ?: ms) - fromMs < VideoEdits.MIN_PART_MS) return@Command p
        retime(id) { it.copy(trimStartMs = fromMs.coerceIn(0L, ms - 1L), trimEndMs = to) }.apply(p)
    }

    /**
     * Video layer [id] showing clip [asset] instead (from its start, filling the layer's frame). In a
     * run it takes the new clip's length, and what follows moves with it.
     */
    fun replace(id: String, asset: Asset) = Command { p ->
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        val withAsset = p.copy(assets = p.assets + (asset.id to asset)).updateNode(id) {
            (it as ImageNode).copy(
                assetId = asset.id, placeholder = false, cutFrom = null,
                crop = CropMath.cover(asset.width, asset.height, n.size.width, n.size.height),
            )
        }
        // Timed as the old clip was, so the change in length is measured from it.
        retime(id, from = p) { it.copy(trimStartMs = 0L, trimEndMs = null) }.apply(withAsset)
    }

    /**
     * Video layer [id] with [change] made to its clip (its part, speed). When the layer is in a run
     * with its own end, it gets shorter or longer by the change, and what follows on its slide moves
     * with it. When it's the clip that sets the design's end, the design ends with it. [from] is the
     * design as it was (its clip measured there), when [p] already holds another change.
     */
    fun retime(id: String, from: Project? = null, change: (VideoClip) -> VideoClip) = Command { p ->
        val before = from ?: p
        val old = before.findNode(id) as? ImageNode ?: return@Command p
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        val oldClip = old.video ?: return@Command p
        val clip = n.video ?: return@Command p
        val newClip = change(clip)
        val oldMs = clipMs(before, old) ?: return@Command p
        val newMs = clipMs(p, n) ?: return@Command p
        val changed = p.updateNode(id) { (it as ImageNode).copy(video = newClip) }
        val topLevel = p.layers.any { it.id == id }
        val a = n.animation
        val start = a?.startMs ?: 0L
        val oldEnd = start + oldClip.playMs(oldMs)
        val newEnd = start + newClip.playMs(newMs)
        if (!topLevel || newClip.loop || oldClip.loop) return@Command changed.longEnoughForClips()
        val slide = slideOf(p, id)
        val windowEnd = a?.endMs
        if (windowEnd == null) {
            // Holds to the design's end. When this clip is what sets that end, the design ends with it.
            val len = p.timeline.durationMs
            if (oldEnd < len) return@Command changed.longEnoughForClips()
            val others = changed.layers.filter { it.id != id }
                .maxOfOrNull { l -> l.animation?.let { it.endMs ?: (it.startMs + 1L) } ?: 0L } ?: 0L
            return@Command changed.withLength(maxOf(newEnd, others)).longEnoughForClips().settled(setOf(id))
        }
        val delta = newEnd - windowEnd
        val q = shift(changed, slide, joinAfter(p, id, start, windowEnd), delta, setOf(id)).updateNode(id) { it.timed(start, newEnd) }
        q.withLength(p.timeline.durationMs + delta).longEnoughForClips().settled().lastHolds(slide)
    }

    /**
     * The longest layer [id] can be: for a clip that doesn't loop, what's left of its file after its
     * start, at its speed; otherwise as long as a design may be.
     */
    fun maxLengthMs(p: Project, id: String): Long {
        val n = p.findNode(id) ?: return AnimationEdits.MAX_LENGTH_MS
        val clip = (n as? ImageNode)?.takeIf { it.isVideo }?.video
        if (clip != null && !clip.loop) {
            val ms = clipMs(p, n) ?: return AnimationEdits.MAX_LENGTH_MS
            return ((ms - clip.trimStartMs) / clip.speed).toLong().coerceAtLeast(VideoEdits.MIN_PART_MS)
        }
        return (AnimationEdits.MAX_LENGTH_MS - start(n)).coerceAtLeast(VideoEdits.MIN_PART_MS)
    }

    /** When layer [id] appears. */
    fun startOf(p: Project, id: String): Long = p.findNode(id)?.let(::start) ?: 0L

    /** How long layer [id] is on screen. */
    fun lengthOf(p: Project, id: String): Long {
        val n = p.findNode(id) ?: return 0L
        val end = if (n is ImageNode && n.isVideo) end(p, n) else n.animation?.endMs ?: p.timeline.durationMs
        return (end - start(n)).coerceAtLeast(0L)
    }

    /**
     * Layer [id] on screen for [ms] (a clip that doesn't loop: up to [maxLengthMs], by playing more or
     * less of its file). Layers that come after it on its slide move by the change, so no gap or
     * overlap is left, and the design gets longer or shorter with them. A layer that held to the
     * design's end sets the design's end, unless something else runs longer.
     */
    fun setLength(id: String, ms: Long) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        val want = ms.coerceIn(VideoEdits.MIN_PART_MS, maxLengthMs(p, id))
        val clip = (n as? ImageNode)?.takeIf { it.isVideo }?.video
        if (clip != null && !clip.loop) {
            val fileMs = clipMs(p, n) ?: return@Command p
            val to = clip.trimStartMs + (want * clip.speed).toLong()
            return@Command retime(id) { it.copy(trimEndMs = to.takeIf { e -> e < fileMs }) }.apply(p)
        }
        val s = start(n)
        val len = p.timeline.durationMs
        val holds = n.animation?.endMs == null
        val oldEnd = n.animation?.endMs ?: len
        val newEnd = s + want
        if (newEnd == oldEnd) return@Command p
        if (p.layers.none { it.id == id }) {
            // Inside a group or collage: just its own time; the design gets long enough for it.
            return@Command p.updateNode(id) { it.timed(s, newEnd) }.withLength(maxOf(len, newEnd)).longEnoughForClips().settled()
        }
        val slide = slideOf(p, id)
        val next = joinAfter(p, id, s, oldEnd)
        val followers = followedAt(p, id, next)
        val delta = newEnd - oldEnd
        val moved = if (followers && !holds) shift(p, slide, next, delta, setOf(id)) else p
        val newLen = when {
            holds -> maxOf(newEnd, p.layers.filter { it.id != id }.maxOfOrNull { l -> l.animation?.let { it.endMs ?: (it.startMs + 1L) } ?: 0L } ?: 0L)
            followers -> len + delta
            else -> maxOf(len, newEnd)
        }
        moved.updateNode(id) { it.timed(s, if (holds && newEnd >= newLen) null else newEnd) }.withLength(newLen).longEnoughForClips().settled(setOf(id))
    }

    /**
     * Photo or clip [id] at place [to] (0 = first) among the [row] of photos and clips it plays with
     * ([row] in playing order). Each shows for as long as before; the fades, gaps and transitions
     * between them stay with the places, and a later one is still drawn over the one before it.
     */
    fun reorder(row: List<String>, id: String, to: Int) = Command { p ->
        val was = row.mapNotNull { r -> p.layers.firstOrNull { it.id == r } as? ImageNode }.sortedBy { start(it) }
        val from = was.indexOfFirst { it.id == id }
        val place = to.coerceIn(0, was.lastIndex.coerceAtLeast(0))
        if (from < 0 || place == from) return@Command p
        val now = was.toMutableList().apply { add(place, removeAt(from)) }
        val last = was.lastIndex
        val ends = was.map { TimelineEdits.endOf(p, it) }
        // How much each shares with the next one (less than 0: a gap), which belongs to the place.
        val shared = (0 until last).map { ends[it] - start(was[it + 1]) }
        fun seen(n: ImageNode): Long {
            val i = was.indexOf(n)
            return (if (i < last) minOf(ends[i], start(was[i + 1])) else ends[i]) - start(n)
        }
        val holds = was[last].animation?.endMs == null
        val len = p.timeline.durationMs
        var t = start(was[0])
        var q = p
        now.forEachIndexed { i, n ->
            val over = if (i < last) shared[i] else 0L
            // A clip is as long as what it plays (on its last picture under a fade); a photo makes up what it shares with the next.
            val clip = n.video?.takeIf { !it.loop }
            val whole = when {
                clip == null -> seen(n) + over.coerceAtLeast(0L)
                i == last && holds -> clip.playMs(clipMs(p, n) ?: (TimelineEdits.endOf(p, n) - start(n)))
                else -> TimelineEdits.endOf(p, n) - start(n)
            }
            val shows = (whole - over.coerceAtLeast(0L)).coerceAtLeast(VideoEdits.MIN_PART_MS)
            val s = t
            // What brings the first one in, and what brings the others in, stay with the places too.
            val look = if (i == 0) was[0] else if (n === was[0]) now[0] else n
            q = q.updateNode(n.id) { old ->
                val timed = old.timed(s, if (i == last && holds) null else s + whole) as ImageNode
                val motion = look.animation?.enter
                val a = (timed.animation ?: LayerAnimation()).copy(enter = motion)
                (timed.withAnimation(a.takeUnless { it.isEmpty }) as ImageNode).copy(transition = look.transition)
            }
            t = s + shows - over.coerceAtMost(0L)
            if (i == last) t = s + whole
        }
        // The same places in the layers, so a later one still covers the one before.
        val spots = was.map { n -> p.layers.indexOfFirst { it.id == n.id } }
        val layers = q.layers.toMutableList()
        now.forEachIndexed { i, n -> layers[spots[i]] = requireNotNull(q.layers.firstOrNull { it.id == n.id }) }
        val filled = ends[last] >= len
        q.copy(layers = layers).let { if (filled || t > len) it.withLength(t) else it }.longEnoughForClips().settled(setOf(now[last].id))
    }

    /** Layer [id] appearing at [ms] instead, for the same length; the design gets long enough for it. */
    fun setStart(id: String, ms: Long) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        val old = start(n)
        val s = ms.coerceIn(0L, (AnimationEdits.MAX_LENGTH_MS - lengthOf(p, id)).coerceAtLeast(0L))
        if (s == old) return@Command p
        val e = n.animation?.endMs?.let { s + (it - old) }
        val q = p.updateNode(id) { it.timed(s, e) }
        (if (e != null && e > q.timeline.durationMs) q.withLength(e) else q).longEnoughForClips().settled()
    }
}
