package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.ClipRuns.timed
import com.insula.gramtools.core.editing.ClipRuns.withLength
import com.insula.gramtools.core.editing.Edits.deepCopy
import com.insula.gramtools.core.editing.VideoEdits.longEnoughForClips
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.removeNodes
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.updateSiblingsOf
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project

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
        val music = p.audio.map { musicEnd(p, it) }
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

    /** Moments worth stepping to: the ends of the design, every layer's start and end, keyframes, the music's ends. */
    fun editPoints(p: Project): List<Long> {
        val len = p.timeline.durationMs
        val points = mutableListOf(0L, len)
        p.layers.forEach { n ->
            points += start(n)
            points += endOf(p, n)
            points += KeyframeEdits.times(n)
        }
        p.audio.forEach { points += it.startMs; points += musicEnd(p, it) }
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
        val second = n.deepCopy(newId).withAnimation(a.copy(startMs = atMs, enter = null).takeUnless { it.isEmpty })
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
        val e = endOf(p, n)
        val gap = e - s
        val slide = ClipRuns.slideOf(p, id)
        val followers = p.layers.any {
            it.id != id && it.animation != null && start(it) >= e && !SlideEdits.spans(p, it.id) && ClipRuns.slideOf(p, it.id) == slide
        }
        val removed = p.removeNodes(setOf(id))
        if (!followers || gap <= 0L) return@Command removed
        ClipRuns.shift(removed, slide, e, -gap, emptySet()).withLength(p.timeline.durationMs - gap).longEnoughForClips()
    }

    /**
     * A copy of top-level layer [id] ([newId]) right after it, for the same length; what came after
     * moves along to make room, and the design gets longer by the same.
     */
    fun duplicateAfter(id: String, newId: String) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        if (p.layers.none { it.id == id }) return@Command p
        val s = start(n)
        val e = endOf(p, n)
        val gap = (e - s).coerceAtLeast(MIN)
        val len = p.timeline.durationMs
        val slide = ClipRuns.slideOf(p, id)
        val followers = p.layers.any {
            it.id != id && it.animation != null && start(it) >= e && !SlideEdits.spans(p, it.id) && ClipRuns.slideOf(p, it.id) == slide
        }
        val moved = if (followers) ClipRuns.shift(p, slide, e, gap, setOf(id)) else p
        val newLen = if (followers || e >= len) len + gap else maxOf(len, e + gap)
        // The original now ends where the copy starts.
        val original = n.timed(s, e)
        val copy = n.deepCopy(newId).timed(e, (e + gap).takeIf { it < newLen })
        moved.withLength(newLen).updateSiblingsOf(id) { siblings ->
            val i = siblings.indexOfFirst { it.id == id }
            siblings.toMutableList().also { it[i] = original; it.add(i + 1, copy) }
        }.longEnoughForClips()
    }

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
