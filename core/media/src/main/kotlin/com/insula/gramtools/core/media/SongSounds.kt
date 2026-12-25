package com.insula.gramtools.core.media

import com.insula.gramtools.core.model.SongListener
import com.insula.gramtools.core.model.SongSound
import java.io.File

/**
 * What songs sound like ([SongSound]: waveform, beats, notes), each decoded once and the last few
 * kept, so its waveform, its beat and its best parts don't each take a wait. Blocking: call it in
 * the background.
 */
object SongSounds {
    private const val KEPT = 3
    private val heard = object : LinkedHashMap<String, SongSound>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SongSound>): Boolean = size > KEPT
    }

    /** The song in [file] (its name says what's in it, so it never changes), or null when its sound can't be read. */
    @Synchronized
    fun read(file: File): SongSound? = heard[file.path] ?: listen(file)?.also { heard[file.path] = it }

    private fun listen(file: File): SongSound? = runCatching {
        var ear: SongListener? = null
        var mono = FloatArray(0)
        val read = SoundReader.read(file) { p, durationUs ->
            val listener = ear ?: SongListener((durationUs / 1000L).coerceAtLeast(1L)).also { ear = it }
            val frames = p.samples.limit() / p.channels
            if (mono.size < frames) mono = FloatArray(frames)
            for (f in 0 until frames) {
                var v = 0
                for (c in 0 until p.channels) v += p.samples.get(f * p.channels + c)
                mono[f] = v / (32768f * p.channels)
            }
            listener.hear(mono, frames, p.startUs, p.rate)
        }
        if (read) ear?.heard() else null
    }.getOrNull()
}
