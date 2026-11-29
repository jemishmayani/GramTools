package com.insula.gramtools.core.model

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a song's loudness says about it: a waveform that shows its quiet and loud parts (not a flat
 * wall, as peaks of today's loud masters are), and where its highlights (a chorus, a drop) likely are.
 */
object SongAnalysis {
    /** How far below the loudest moment still shows as a sliver, in decibels. */
    private const val RANGE_DB = 30.0

    /**
     * Loudness 0..1 per slot from each slot's sum of squared samples (0..1 scale) and how many
     * samples it holds: decibels of the slot's RMS, from [RANGE_DB] below the loudest slot to the
     * loudest. Slots nothing was decoded into take the one before them.
     */
    fun loudness(sumSquares: DoubleArray, counts: IntArray): FloatArray {
        val n = minOf(sumSquares.size, counts.size)
        val db = DoubleArray(n) { Double.NaN }
        for (i in 0 until n) {
            if (counts[i] > 0) db[i] = 20.0 * log10(max(sqrt(sumSquares[i] / counts[i]), 1e-6))
        }
        for (i in 0 until n) if (db[i].isNaN()) db[i] = if (i > 0) db[i - 1] else Double.NaN
        val known = db.filter { !it.isNaN() }
        if (known.isEmpty()) return FloatArray(n)
        val hi = known.max()
        val lo = hi - RANGE_DB
        return FloatArray(n) { i -> if (db[i].isNaN()) 0f else ((db[i] - lo) / RANGE_DB).toFloat().coerceIn(MIN_SHOWN, 1f) }
    }

    /** The quietest a slot is drawn, so silence still shows as a line. */
    private const val MIN_SHOWN = 0.03f

    /**
     * Up to [count] places a [partMs]-long part could start that are likely highlights, best first:
     * where the song is loudest for the whole part, preferring places where it gets louder just as
     * the part begins (a chorus or a drop coming in). They're at least three quarters of a part apart.
     * [loudness] is spread evenly over the [songMs]-long song.
     */
    fun highlights(loudness: FloatArray, songMs: Long, partMs: Long, count: Int = 3): List<Long> {
        val n = loudness.size
        if (n == 0 || songMs <= 0L || partMs >= songMs) return emptyList()
        val msPer = songMs.toDouble() / n
        val w = (partMs / msPer).roundToInt().coerceIn(1, n)
        val lead = (RISE_MS / msPer).roundToInt().coerceAtLeast(1)
        val sum = DoubleArray(n + 1)
        for (i in 0 until n) sum[i + 1] = sum[i] + loudness[i]
        fun mean(a: Int, b: Int): Double {
            val s = a.coerceIn(0, n)
            val e = b.coerceIn(0, n)
            return if (e <= s) 0.0 else (sum[e] - sum[s]) / (e - s)
        }
        val scored = (0..n - w).map { i ->
            val rise = mean(i, i + lead) - mean(i - lead, i)
            i to mean(i, i + w) + RISE_WEIGHT * rise.coerceAtLeast(0.0)
        }.sortedByDescending { it.second }
        val apart = (w * 0.75).roundToInt().coerceAtLeast(1)
        val picked = mutableListOf<Int>()
        for ((i, _) in scored) {
            if (picked.none { kotlin.math.abs(it - i) < apart }) picked += i
            if (picked.size == count) break
        }
        return picked.map { (it * msPer).toLong().coerceIn(0L, songMs - partMs) }
    }

    /** How far either side of a start its rise in loudness is measured. */
    private const val RISE_MS = 2_000.0
    private const val RISE_WEIGHT = 0.6
}
