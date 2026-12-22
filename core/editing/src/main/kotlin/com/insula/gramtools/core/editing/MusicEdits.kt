package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AudioTrack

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
        val track = AudioTrack(trackId, song.id, trimEndMs = if (songMs > len) len else null, fadeOutMs = minOf(1000L, len / 4))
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
            fadeOutMs = minOf(1000L, minOf(len, pt.lengthMs) / 4),
        )
        p.copy(
            audio = listOf(track),
            assets = p.assets + (song.id to song),
            timeline = if (p.timeline.durationMs > 0L) p.timeline else p.timeline.copy(durationMs = len),
        )
    }

    fun change(change: (AudioTrack) -> AudioTrack) = Command { p ->
        val t = p.audio.firstOrNull() ?: return@Command p
        val next = change(t)
        if (next == t) p else p.copy(audio = listOf(next) + p.audio.drop(1))
    }

    /** Turns the music off or on; its volume is kept (music turned all the way down comes back at full). */
    fun setMuted(muted: Boolean) = change { it.copy(muted = muted, volume = if (!muted && it.volume <= 0f) 1f else it.volume) }

    val remove = Command { p -> if (p.audio.isEmpty()) p else p.copy(audio = emptyList()) }
}
