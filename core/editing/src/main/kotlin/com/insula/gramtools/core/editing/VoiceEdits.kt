package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.Project

/** Voice recordings over a design: each plays once from its own moment, and the music goes quieter under it. */
object VoiceEdits {
    /** [recording] starts at [atMs]. A design it runs past gets longer, up to the most a design can be. */
    fun add(id: String, recording: Asset, atMs: Long) = Command { p ->
        val start = atMs.coerceAtLeast(0L)
        val needed = (start + recording.durationMs).coerceAtMost(AnimationEdits.MAX_LENGTH_MS)
        val longer = if (needed > p.timeline.durationMs) p.copy(timeline = p.timeline.copy(durationMs = needed.coerceAtLeast(AnimationEdits.MIN_LENGTH_MS))) else p
        longer.copy(
            assets = p.assets + (recording.id to recording),
            voice = (p.voice + AudioTrack(id, recording.id, startMs = start, duckUnderClips = false)).sortedBy { it.startMs },
        )
    }

    private fun Project.voice(id: String, change: (AudioTrack) -> AudioTrack): Project {
        val next = voice.map { if (it.id == id) change(it) else it }
        return if (next == voice) this else copy(voice = next.sortedBy { it.startMs })
    }

    fun change(id: String, change: (AudioTrack) -> AudioTrack) = Command { p -> p.voice(id, change) }

    /** Recording [id] starts at [atMs] instead, always inside the design. */
    fun moveTo(id: String, atMs: Long) = Command { p ->
        p.voice(id) { it.copy(startMs = atMs.coerceIn(0L, (p.timeline.durationMs - VideoEdits.MIN_PART_MS).coerceAtLeast(0L))) }
    }

    fun remove(id: String) = Command { p -> if (p.voice.none { it.id == id }) p else p.copy(voice = p.voice.filter { it.id != id }) }
}
