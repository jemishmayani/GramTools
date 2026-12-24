package com.insula.gramtools.core.media

import com.insula.gramtools.core.model.SongBeats
import java.io.File
import kotlin.math.PI
import kotlin.math.exp

/** Finds a song's beats ([SongBeats]) from its file. Decodes all of it: call it in the background. */
object BeatReader {
    /** The beats, in ms from the file's start; none when there's no steady beat, null when its sound can't be read. */
    fun read(file: File): List<Long>? = runCatching {
        var energy = FloatArray(0)
        var low = FloatArray(0)
        var last = -1
        // Everything above the bass and the kick drum taken out, by the same soft filter twice.
        var a = 0.0
        var b = 0.0
        val read = SoundReader.read(file) { p, durationUs ->
            if (energy.isEmpty()) {
                val hops = (durationUs / 1000.0 / SongBeats.HOP_MS).toInt() + 2
                energy = FloatArray(hops)
                low = FloatArray(hops)
            }
            val k = 1.0 - exp(-2.0 * PI * BASS_HZ / p.rate)
            val perHop = p.rate * SongBeats.HOP_MS / 1000.0
            val first = p.startUs / 1_000_000.0 * p.rate
            val frames = p.samples.limit() / p.channels
            for (f in 0 until frames) {
                var v = 0.0
                for (c in 0 until p.channels) v += p.samples.get(f * p.channels + c)
                v /= 32768.0 * p.channels
                a += k * (v - a)
                b += k * (a - b)
                val hop = ((first + f) / perHop).toInt()
                if (hop !in energy.indices) continue
                energy[hop] += (v * v / perHop).toFloat()
                low[hop] += (b * b / perHop).toFloat()
                last = maxOf(last, hop)
            }
        }
        if (!read || last < 0) null else SongBeats.find(energy.copyOf(last + 1), low.copyOf(last + 1))
    }.getOrNull()

    private const val BASS_HZ = 150.0
}
