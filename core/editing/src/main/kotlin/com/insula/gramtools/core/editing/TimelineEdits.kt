package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.ClipRuns.settled
import com.insula.gramtools.core.editing.ClipRuns.timed
import com.insula.gramtools.core.editing.ClipRuns.withLength
import com.insula.gramtools.core.editing.Edits.deepCopy
import com.insula.gramtools.core.editing.VideoEdits.cutAt
import com.insula.gramtools.core.editing.VideoEdits.longEnoughForClips
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.removeNodes
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.updateSiblingsOf
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect

/**
 * The Timeline view's edits: every layer (and the music) handled on its own, in time. Split, trim to
 * the playhead, move, delete or duplicate with the rest moving along, and the design's total length.
 * Videos use their clip-aware edits ([VideoEdits], [ClipRuns]); other layers their time on screen.
 */
object TimelineEdits {
    private const val MIN = VideoEdits.MIN_PART_MS

    /** A layer that holds to the design's end counts as needing at least this long when fitting. */
    const val HOLD_MS = 1_000L

    private fun start(n: Node) = ClipRuns.start(n)

    /** When layer [n] leaves the screen: its own end, a video's clip end, otherwise the design's end. */
    fun endOf(p: Project, n: Node): Long =
        if (n is ImageNode && n.isVideo) ClipRuns.end(p, n) else n.animation?.endMs ?: p.timeline.durationMs

    /**
     * The Timeline's rows, front-most first. Photos and clips next to each other in the layers that
     * follow one another in time (as a Reel from photos has them, each fading in over the last
     * moments of the one before) share a row, in the order they play; every other layer has its own.
     */
    fun rows(p: Project): List<List<Node>> {
        val rows = ArrayList<MutableList<Node>>()
        for (n in p.layers.asReversed()) {
            val row = rows.lastOrNull()
            if (row != null && inTurn(n) && row.all { inTurn(it) && follow(p, it, n) }) row += n else rows += mutableListOf(n)
        }
        return rows.map { row -> row.sortedBy { start(it) } }
    }

    /** A photo or clip that's on screen for a part of the design. */
    private fun inTurn(n: Node): Boolean = n is ImageNode && n.animation.let { it != null && (it.startMs > 0L || it.endMs != null) }

    /** True when [a] and [b] are one after the other, sharing at most a crossfade. */
    private fun follow(p: Project, a: Node, b: Node): Boolean {
        val (first, next) = if (start(a) <= start(b)) a to b else b to a
        val shared = endOf(p, first) - start(next)
        val shorter = minOf(endOf(p, first) - start(first), endOf(p, next) - start(next))
        return start(first) < start(next) && shared <= minOf(ClipRuns.MAX_OVERLAP_MS, shorter / 2)
    }

    /** How long music track [t] plays: the part of its song used. */
    fun musicLength(p: Project, t: AudioTrack): Long {
        val song = p.assets[t.assetId]?.durationMs ?: 0L
        return ((t.trimEndMs ?: song) - t.trimStartMs).coerceAtLeast(0L)
    }

    /** When music track [t] stops. */
    fun musicEnd(p: Project, t: AudioTrack): Long = t.startMs + musicLength(p, t)

    /**
     * Where the content ends: the last layer's end, clip end or song end. A layer that simply holds
     * to the design's end counts as [HOLD_MS] past its start, so fitting never squeezes it away.
     */
    fun contentEnd(p: Project): Long {
        val layers = p.layers.map { n ->
            val holds = n.animation?.endMs == null && !(n is ImageNode && n.video?.loop == false)
            if (holds) start(n) + HOLD_MS else endOf(p, n)
        }
        val music = (p.audio + p.voice).map { musicEnd(p, it) }
        return (layers + music).maxOrNull() ?: 0L
    }

    /** The design as long as its content ([contentEnd]). */
    val fitToContent = Command { p ->
        val end = contentEnd(p)
        if (end <= 0L) p else AnimationEdits.setLength(end).apply(p)
    }

    /** The design as long as its music plays. */
    val fitToMusic = Command { p ->
        val t = p.audio.firstOrNull() ?: return@Command p
        AnimationEdits.setLength(musicEnd(p, t)).apply(p)
    }

    /** The design's total length ([ms]); layers past it are cut there. */
    fun setTotal(ms: Long) = AnimationEdits.setLength(ms)

    /** What a design [ms] long would do to its layers: how many are [cut] short, and how many start after it and are [moved] in. */
    data class LengthEffect(val cut: Int, val moved: Int)

    /** The effect on [p]'s layers of making it [ms] long ([setTotal]). Layers that hold to the design's end just hold less. */
    fun effectOf(p: Project, ms: Long): LengthEffect {
        val moved = p.layers.count { start(it) >= ms - MIN }
        val cut = p.layers.count { n ->
            val ends = n.animation?.endMs != null || (n is ImageNode && n.video?.loop == false)
            start(n) < ms - MIN && ends && minOf(endOf(p, n), p.timeline.durationMs) > ms
        }
        return LengthEffect(cut, moved)
    }

    /** Moments worth stepping to: the ends of the design, every layer's start and end, keyframes, the music's ends. */
    fun editPoints(p: Project): List<Long> {
        val len = p.timeline.durationMs
        val points = mutableListOf(0L, len)
        p.layers.forEach { n ->
            points += start(n)
            points += endOf(p, n)
            points += KeyframeEdits.times(n)
        }
        (p.audio + p.voice).forEach { points += it.startMs; points += musicEnd(p, it) }
        p.subtitles?.lines?.forEach { points += it.startMs }
        return points.filter { it in 0L..len }.distinct().sorted()
    }

    /**
     * Cuts layer [id] in two at [atMs]: the first part ends there (keeping its In), the second
     * ([newId], just above it) starts there (keeping its Out). Videos cut their clip at that frame.
     * Moments too near either end aren't cut.
     */
    fun split(id: String, atMs: Long, newId: String) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (n is ImageNode && n.video != null) return@Command VideoEdits.split(id, atMs, newId).apply(p)
        if (p.timeline.durationMs <= 0L) return@Command p
        val a = n.animation ?: LayerAnimation()
        val end = a.endMs ?: p.timeline.durationMs
        if (atMs <= a.startMs + MIN || atMs >= end - MIN) return@Command p
        val first = n.withAnimation(a.copy(endMs = atMs, exit = null))
        val second = n.deepCopy(newId).plainCut().withAnimation(a.cutAt(atMs).takeUnless { it.isEmpty })
        p.updateSiblingsOf(id) { siblings ->
            val i = siblings.indexOfFirst { it.id == id }
            siblings.toMutableList().also { it[i] = first; it.add(i + 1, second) }
        }
    }

    /** Layer [id] starts at [atMs] instead: what came before the playhead is cut off (a video skips that part). */
    fun cutBefore(id: String, atMs: Long) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (n is ImageNode && n.video != null) return@Command VideoEdits.trimHead(n, atMs).apply(p)
        if (atMs <= start(n) || atMs >= endOf(p, n) - MIN) return@Command p
        p.updateNode(id) { it.timed(atMs, n.animation?.endMs) }
    }

    /** Layer [id] ends at [atMs] instead: what comes after the playhead is cut off. */
    fun cutAfter(id: String, atMs: Long) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (n is ImageNode && n.video != null) return@Command VideoEdits.trimTail(n, atMs).apply(p)
        if (atMs <= start(n) + MIN || atMs >= endOf(p, n)) return@Command p
        p.updateNode(id) { it.timed(start(n), atMs) }
    }

    /** Layer [id] starts at [atMs], for the same length. */
    fun moveTo(id: String, atMs: Long) = ClipRuns.setStart(id, atMs)

    /**
     * Removes top-level layer [id]; what came after it on its slide moves up to close the gap and
     * the design gets shorter by the same (a layer inside a group or collage is just removed).
     */
    fun deleteRippled(id: String) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (p.layers.none { it.id == id }) return@Command Edits.delete(listOf(id)).apply(p)
        val s = start(n)
        val next = ClipRuns.joinAfter(p, id, s, endOf(p, n))
        val gap = next - s
        val removed = p.removeNodes(setOf(id))
        if (gap <= 0L || !ClipRuns.followedAt(p, id, next)) return@Command removed
        ClipRuns.shift(removed, ClipRuns.slideOf(p, id), next, -gap, emptySet())
            .withLength(p.timeline.durationMs - gap).longEnoughForClips().settled()
    }

    /** True when photo or clip [id] is one of several that play one after another (a Reel from photos). */
    fun takesTurns(p: Project, id: String): Boolean =
        p.timeline.durationMs > 0L && rows(p).any { row -> row.size > 1 && row.any { it.id == id } }

    /**
     * [p] as it's edited at [ms]: everything in it, but of photos and clips that play one after
     * another in the same place only the one of that moment, or the [selected] one. With all of them
     * there, the last would cover the others, and touching the photo you see would pick that one.
     */
    fun restAt(p: Project, ms: Long, selected: Set<String> = emptySet()): Project {
        if (p.timeline.durationMs <= 0L) return p
        val away = HashSet<String>()
        for (row in rows(p)) {
            if (row.size < 2) continue
            val shown = row.filter { it.id in selected }.ifEmpty { listOf(row.lastOrNull { start(it) <= ms && !it.hidden } ?: row.first()) }
            val at = shown.mapNotNull { p.artboardBounds(it.id) }
            val ids = shown.mapTo(HashSet()) { it.id }
            row.filter { n -> n.id !in ids && p.artboardBounds(n.id)?.let { b -> at.any { covers(it, b) } } == true }.mapTo(away) { it.id }
        }
        return if (away.isEmpty()) p else p.copy(layers = p.layers.filter { it.id !in away })
    }

    /** True when [a] and [b] are in about the same place: they share most of the smaller one. */
    private fun covers(a: Rect, b: Rect): Boolean {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return w > 0f && h > 0f && w * h > minOf(a.width * a.height, b.width * b.height) / 2f
    }

    /**
     * Removes [id], one of several photos that play one after another, with no blank moment left where
     * it was: the ones after it move up, and without the last one the design ends where the one
     * before it does (or where another layer's own time ends, if that's later).
     */
    fun deleteFromTurns(id: String) = Command { p ->
        val row = rows(p).firstOrNull { r -> r.size > 1 && r.any { it.id == id } } ?: return@Command deleteRippled(id).apply(p)
        if (row.last().id != id) return@Command deleteRippled(id).apply(p)
        val removed = p.removeNodes(setOf(id))
        val before = endOf(p, row[row.lastIndex - 1])
        val others = removed.layers.mapNotNull { n -> endOf(p, n).takeIf { n.animation?.endMs != null || (n is ImageNode && n.video?.loop == false) } }
        val end = (others + before).max()
        if (end >= p.timeline.durationMs) removed else AnimationEdits.setLength(end).apply(removed)
    }

    /**
     * A copy of top-level layer [id] ([newId]) right after it, for the same length; what came after
     * moves along to make room, and the design gets longer by the same.
     */
    fun duplicateAfter(id: String, newId: String) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (p.layers.none { it.id == id }) return@Command p
        // A still design has no "after": a copy beside it, as on the canvas.
        if (p.timeline.durationMs <= 0L) return@Command Edits.duplicate(listOf(id), listOf(newId)).apply(p)
        val s = start(n)
        val e = endOf(p, n)
        // The copy comes in where the next layer did, so photos that fade into each other still do.
        val next = ClipRuns.joinAfter(p, id, s, e)
        val gap = (next - s).coerceAtLeast(MIN)
        val copyEnd = next + (e - s).coerceAtLeast(MIN)
        val len = p.timeline.durationMs
        val followers = ClipRuns.followedAt(p, id, next)
        val moved = if (followers) ClipRuns.shift(p, ClipRuns.slideOf(p, id), next, gap, setOf(id)) else p
        val newLen = if (followers || e >= len) len + gap else maxOf(len, copyEnd)
        val original = n.timed(s, e)
        val copy = n.deepCopy(newId).plainCut().timed(next, copyEnd.takeIf { it < newLen })
        moved.withLength(newLen).updateSiblingsOf(id) { siblings ->
            val i = siblings.indexOfFirst { it.id == id }
            siblings.toMutableList().also { it[i] = original; it.add(i + 1, copy) }
        }.longEnoughForClips().settled()
    }

    /** What a drag on a layer's bar holds: its start, its end, or all of it. */
    enum class Grip { START, END, MOVE }

    /**
     * When a layer on screen from [startMs] to [endMs] is dragged by [byMs] in a design [lenMs] long:
     * its new start and end, always inside the design and at least [MIN] apart, wherever it was
     * before (older designs can hold layers that run past the end). [snap] pulls a moment to one near it.
     */
    fun dragged(grip: Grip, startMs: Long, endMs: Long, byMs: Long, lenMs: Long, snap: (Long) -> Long = { it }): Pair<Long, Long> {
        val len = lenMs.coerceAtLeast(MIN)
        val s0 = startMs.coerceIn(0L, len - MIN)
        val e0 = endMs.coerceIn(s0 + MIN, len)
        return when (grip) {
            Grip.START -> snap(startMs + byMs).coerceIn(0L, e0 - MIN) to e0
            Grip.END -> s0 to snap(endMs + byMs).coerceIn(s0 + MIN, len)
            Grip.MOVE -> {
                val span = (endMs - startMs).coerceIn(MIN, len)
                val s = snap(startMs + byMs).coerceIn(0L, len - span)
                s to s + span
            }
        }
    }

    /** Without a transition from the one before: a cut within one photo, or a copy of it. */
    private fun com.insula.gramtools.core.model.Node.plainCut(): com.insula.gramtools.core.model.Node = if (this is ImageNode && transition != null) copy(transition = null) else this

    private fun Project.music(change: (AudioTrack) -> AudioTrack): Project {
        val t = audio.firstOrNull() ?: return this
        val next = change(t)
        return if (next == t) this else copy(audio = listOf(next) + audio.drop(1))
    }

    /** The music starts playing at [atMs] of the design (the same part of the song). */
    fun moveMusicTo(atMs: Long) = Command { p -> p.music { it.copy(startMs = atMs.coerceAtLeast(0L)) } }

    /** The music starts at [atMs], skipping the part of the song before it. */
    fun cutMusicBefore(atMs: Long) = Command { p ->
        p.music { t ->
            if (atMs <= t.startMs || atMs >= musicEnd(p, t) - MIN) t
            else t.copy(startMs = atMs, trimStartMs = t.trimStartMs + (atMs - t.startMs))
        }
    }

    /** The music stops at [atMs]. */
    fun cutMusicAfter(atMs: Long) = Command { p ->
        p.music { t ->
            if (atMs <= t.startMs + MIN || atMs >= musicEnd(p, t)) t
            else t.copy(trimEndMs = t.trimStartMs + (atMs - t.startMs))
        }
    }
}
