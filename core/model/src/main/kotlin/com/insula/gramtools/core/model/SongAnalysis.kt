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
    /** The most and least a waveform spans below its loudest moment, in decibels. */
    private const val RANGE_DB = 30.0
    private const val MIN_RANGE_DB = 12.0

    /**
     * Loudness 0..1 per slot from each slot's sum of squared samples (0..1 scale) and how many
     * samples it holds: decibels of the slot's RMS, scaled to the song's own range (from just under
     * its quietest stretches to its loudest, 12 to 30 dB), so a loudly mastered song whose verses are
     * only a few dB quieter than its chorus still shows them apart. Slots nothing was decoded into
     * take the one before them.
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
        val quiet = known.sorted()[(known.size * QUIET_SHARE).toInt().coerceAtMost(known.size - 1)]
        val lo = (quiet - 3.0).coerceIn(hi - RANGE_DB, hi - MIN_RANGE_DB)
        val range = hi - lo
        return FloatArray(n) { i -> if (db[i].isNaN()) 0f else ((db[i] - lo) / range).toFloat().coerceIn(MIN_SHOWN, 1f) }
    }

    /** The quietest stretches: this share of the song is quieter (the rest of the scale starts there). */
    private const val QUIET_SHARE = 0.05

    /** The quietest a slot is drawn, so silence still shows as a line. */
    private const val MIN_SHOWN = 0.03f

    /**
     * [loudness] as it's drawn: each moment also by how it ranks among the song's others, so a song
     * that's loud from start to end (where every bar would nearly touch the top) still shows its shape.
     */
    fun drawn(loudness: FloatArray): FloatArray {
        val n = loudness.size
        if (n < 2) return loudness.copyOf()
        val sorted = loudness.sortedArray()
        return FloatArray(n) { i ->
            val v = loudness[i]
            // The middle of the moments as loud as this one: equal ones are drawn the same.
            val rank = (firstAtLeast(sorted, v) + firstOver(sorted, v)) / 2f / n
            (v * (1f - RANK_SHARE + RANK_SHARE * rank)).coerceAtLeast(MIN_SHOWN)
        }
    }

    private fun firstAtLeast(sorted: FloatArray, v: Float): Int = first(sorted) { it >= v }
    private fun firstOver(sorted: FloatArray, v: Float): Int = first(sorted) { it > v }

    /** The first place in [sorted] where [holds] is true (it stays true from there on), or its size. */
    private inline fun first(sorted: FloatArray, holds: (Float) -> Boolean): Int {
        var a = 0
        var b = sorted.size
        while (a < b) {
            val m = (a + b) / 2
            if (holds(sorted[m])) b = m else a = m + 1
        }
        return a
    }

    /** How much of a drawn bar's height goes by rank. */
    private const val RANK_SHARE = 0.65f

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
