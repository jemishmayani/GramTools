package com.insula.gramtools.core.media

import java.io.File

/**
 * A song's loudness over time, for drawing its waveform: [POINTS] values from 0 to 1, evenly
 * spread over the whole file (about 5 a second for a 3-minute song, enough to zoom in on). Loudness
 * is each moment's RMS in decibels against the loudest moment ([SongAnalysis.loudness]), so quiet
 * verses and loud choruses look different. Decodes the audio once; blocking (call in the background).
 */
object Waveforms {
    const val POINTS = 1000

    fun read(file: File): FloatArray? = runCatching {
        val sums = DoubleArray(POINTS)
        val counts = IntArray(POINTS)
        val read = SoundReader.read(file) { p, durationUs ->
            val slot = ((p.startUs.toDouble() / durationUs) * POINTS).toInt().coerceIn(0, POINTS - 1)
            // Every 8th sample is plenty for a picture of loudness.
            var k = 0
            while (k < p.samples.limit()) {
                val v = p.samples.get(k) / 32768.0
                sums[slot] += v * v
                counts[slot]++
                k += 8
            }
        }
        if (!read || counts.all { it == 0 }) null else com.insula.gramtools.core.model.SongAnalysis.loudness(sums, counts)
    }.getOrNull()
}
