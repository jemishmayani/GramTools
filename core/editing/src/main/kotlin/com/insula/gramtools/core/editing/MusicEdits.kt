package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.SongBeats
import kotlin.math.abs

/** The design's music track. One undo step each. */
object MusicEdits {
    /** A still design that gets music becomes this long (or the song's length, if shorter). */
    const val STILL_LENGTH_MS = 15_000L

    /**
     * Puts [song] under the design (replacing any track): it starts at the beginning and is cut to
     * the design's length; a still design gets [STILL_LENGTH_MS].
     */
    fun set(song: Asset, trackId: String) = Command { p ->
        val songMs = song.durationMs.coerceAtLeast(1L)
        val len = if (p.timeline.durationMs > 0L) p.timeline.durationMs else minOf(songMs, STILL_LENGTH_MS)
        val track = AudioTrack(trackId, song.id, trimEndMs = if (songMs > len) len else null, fadeOutMs = minOf(1000L, len / 4), beats = beatsOf(p, song))
        p.copy(
            audio = listOf(track),
            assets = p.assets + (song.id to song),
            timeline = if (p.timeline.durationMs > 0L) p.timeline else p.timeline.copy(durationMs = len),
        )
    }

    /**
     * Puts [song] under the design (replacing any track), playing [part] of it from the design's
     * start. A still design gets the part's length.
     */
    fun setPart(song: Asset, trackId: String, part: com.insula.gramtools.core.model.SongPart) = Command { p ->
        val songMs = song.durationMs.coerceAtLeast(1L)
        val pt = part.within(songMs)
        val len = if (p.timeline.durationMs > 0L) p.timeline.durationMs else pt.lengthMs.coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)
        val track = AudioTrack(
            trackId, song.id, trimStartMs = pt.fromMs, trimEndMs = pt.toMs.takeIf { it < songMs },
            fadeOutMs = minOf(1000L, minOf(len, pt.lengthMs) / 4), beats = beatsOf(p, song),
        )
        p.copy(
            audio = listOf(track),
            assets = p.assets + (song.id to song),
            timeline = if (p.timeline.durationMs > 0L) p.timeline else p.timeline.copy(durationMs = len),
        )
    }

    /** The beats already found in [song]: they're in its file, whichever part of it plays. */
    private fun beatsOf(p: Project, song: Asset): List<Long> = p.audio.firstOrNull { it.assetId == song.id }?.beats.orEmpty()

    fun change(change: (AudioTrack) -> AudioTrack) = Command { p ->
        val t = p.audio.firstOrNull() ?: return@Command p
        val next = change(t)
        if (next == t) p else p.copy(audio = listOf(next) + p.audio.drop(1))
    }

    /** Turns the music off or on; its volume is kept (music turned all the way down comes back at full). */
    fun setMuted(muted: Boolean) = change { it.copy(muted = muted, volume = if (!muted && it.volume <= 0f) 1f else it.volume) }

    /** The moments of the song's beats ([beats], in ms of its file) marked on the timeline; empty takes the marks away. */
    fun setBeats(beats: List<Long>) = change { it.copy(beats = beats) }

    /** Beats on the design's own time, for marks and snapping; none while the music's off its time. */
    fun beats(p: Project): List<Long> {
        val t = p.audio.firstOrNull()?.takeIf { it.beats.isNotEmpty() } ?: return emptyList()
        return SongBeats.onDesign(t, p.assets[t.assetId]?.durationMs ?: return emptyList(), p.timeline.durationMs)
    }

    /** Where one photo or clip gives way to the next: the next begins at [from] and the one before is gone at [to] (later, when they fade into each other). */
    data class Cut(val from: Long, val to: Long) {
        /** When it's seen to change. */
        val at: Long get() = (from + to) / 2
    }

    fun cuts(p: Project): List<Cut> {
        val pictures = p.layers.filterIsInstance<ImageNode>()
        val starts = pictures.map { ClipRuns.start(it) }.toSet()
        return pictures.mapNotNull { n ->
            val end = TimelineEdits.endOf(p, n)
            if (end >= p.timeline.durationMs) return@mapNotNull null
            val from = ClipRuns.joinAfter(p, n.id, ClipRuns.start(n), end)
            Cut(from, end).takeIf { from in starts && from > ClipRuns.start(n) }
        }.distinct().sortedBy { it.from }
    }

    /**
     * Every cut ([cuts]) on its nearest beat, or the next nearest when a clip has nothing more to show
     * there or a photo would be gone in a blink. A cut that can't reach any beat close by stays put.
     */
    val cutToBeats = Command { p ->
        val beats = beats(p)
        if (beats.isEmpty()) return@Command p
        var now = p
        for (cut in cuts(p)) {
            val near = beats.filter { abs(it - cut.at) <= MOST_MOVED_MS }.sortedBy { abs(it - cut.at) }
            now = near.firstNotNullOfOrNull { to -> if (to == cut.at) now else moveCut(now, cut, to - cut.at) } ?: now
        }
        now
    }

    /** The furthest [cutToBeats] moves a cut. */
    private const val MOST_MOVED_MS = 1_500L

    /** The shortest a photo or clip gets from it. */
    private const val SHORTEST_MS = 300L

    private fun moveCut(p: Project, cut: Cut, by: Long): Project? {
        val from = cut.from + by
        val to = cut.to + by
        // Words and shapes that come or go right at the cut keep to it.
        val ending = p.layers.filter { TimelineEdits.endOf(p, it) == cut.to }
        val starting = p.layers.filter { ClipRuns.start(it) == cut.from }
        if (to > p.timeline.durationMs || from < 0L) return null
        if (ending.any { from - ClipRuns.start(it) < SHORTEST_MS } || starting.any { TimelineEdits.endOf(p, it) - to < SHORTEST_MS }) return null
        var next = p
        for (n in ending) {
            if (n is ImageNode && n.video != null) {
                val clip = requireNotNull(n.video)
                val clipMs = p.assets[n.assetId]?.durationMs ?: return null
                // It would run out before the beat, and stand still until it.
                if (!clip.loop && clip.trimStartMs + (to - ClipRuns.start(n)) * clip.speed > clipMs) return null
                next = VideoEdits.trimTail(n, to).apply(next)
            } else next = with(ClipRuns) { next.updateNode(n.id) { it.timed(ClipRuns.start(n), to) } }
        }
        for (n in starting) {
            next = if (n is ImageNode && n.video != null) VideoEdits.trimHead(n, from).apply(next)
            else with(ClipRuns) { next.updateNode(n.id) { it.timed(from, n.animation?.endMs) } }
        }
        // A clip that couldn't start that early (nothing filmed before it): the cut stays where it was.
        val done = ending.all { n -> next.layers.first { it.id == n.id }.let { TimelineEdits.endOf(next, it) } == to } && starting.all { n -> ClipRuns.start(next.layers.first { it.id == n.id }) == from }
        return next.takeIf { done }
    }

    val remove = Command { p -> if (p.audio.isEmpty()) p else p.copy(audio = emptyList()) }
}
