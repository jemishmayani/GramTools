package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where a song's beats are. From how its loudness jumps: first the tempo those jumps repeat at,
 * then the run of moments about that far apart that falls on the most of them, so beats go on
 * through a quiet bar and follow a song whose tempo drifts a little.
 */
object SongBeats {
    /** Loudness is measured this often. */
    const val HOP_MS = 10.0

    private const val SLOWEST_BPM = 60.0
    private const val FASTEST_BPM = 180.0

    /** The tempo people tap along at when a song could be counted at two: about 120 a minute. */
    private const val LIKELY_BPM = 118.0

    /** How strictly beats keep to the tempo. */
    private const val STEADY = 100.0

    /** How much clearer than the rest of the song its beats must be. */
    private const val CLEAR = 1.6

    /**
     * The beats of a song, in ms from its start, or none when it has no steady beat. [energy] is its
     * loudness (sum of squares per sample) in each [HOP_MS]; [low] the same for its low sounds, where drums and bass are.
     */
    fun find(energy: FloatArray, low: FloatArray): List<Long> {
        val n = minOf(energy.size, low.size)
        if (n < 300) return emptyList() // under 3 seconds
        val a = jumps(energy, n)
        val b = jumps(low, n)
        val onset = DoubleArray(n) { a[it] + b[it] }
        if (onset.all { it <= 0.0 }) return emptyList()
        val period = tempo(onset) ?: return emptyList()
        val beats = follow(onset, period)
        if (beats.size < 4) return emptyList()
        // A song with no real beat gives moments no louder than the rest.
        val on = beats.sumOf { i -> (max(0, i - 2)..minOf(n - 1, i + 2)).maxOf { onset[it] } } / beats.size
        val typical = (0 until n step 5).sumOf { i -> (i until minOf(n, i + 5)).maxOf { onset[it] } } / ((n + 4) / 5)
        if (on < typical * CLEAR) return emptyList()
        return beats.map { (it * HOP_MS).toLong() }
    }

    /** How much louder each moment is than the one before, against the song's usual; 0 when it isn't. */
    private fun jumps(e: FloatArray, n: Int): DoubleArray {
        val db = DoubleArray(n) { ln(1e-7 + e[it].coerceAtLeast(0f)) }
        val d = DoubleArray(n)
        for (i in 2 until n) d[i] = max(0.0, db[i] - db[i - 2]).coerceAtMost(4.0)
        // Against the second around it, so a quiet verse's beats count as much as a chorus's.
        val w = 50
        val sum = DoubleArray(n + 1)
        for (i in 0 until n) sum[i + 1] = sum[i] + d[i]
        val out = DoubleArray(n) { i ->
            val s = max(0, i - w)
            val t = minOf(n, i + w)
            max(0.0, d[i] - (sum[t] - sum[s]) / (t - s))
        }
        val spread = sqrt(out.sumOf { it * it } / n)
        if (spread > 0) for (i in out.indices) out[i] /= spread
        return out
    }

    /** The gap between beats, in hops, or null when nothing repeats. */
    private fun tempo(onset: DoubleArray): Double? {
        val soft = smooth(onset)
        val n = soft.size
        val from = (60_000.0 / FASTEST_BPM / HOP_MS).toInt()
        val to = (60_000.0 / SLOWEST_BPM / HOP_MS).toInt().coerceAtMost(n / 3)
        if (to <= from) return null
        fun same(lag: Int): Double {
            var s = 0.0
            for (i in lag until n) s += soft[i] * soft[i - lag]
            return s / (n - lag)
        }
        // How well it repeats at each gap: also at twice it, as a real beat does.
        val match = DoubleArray(2 * to + 2) { if (it >= from) same(it) else 0.0 }
        fun score(lag: Int): Double {
            val bpm = 60_000.0 / (lag * HOP_MS)
            val octaves = ln(bpm / LIKELY_BPM) / ln(2.0)
            return (match[lag] + 0.5 * maxOf(match[2 * lag - 1], match[2 * lag], match[2 * lag + 1])) * exp(-0.5 * (octaves / 0.9) * (octaves / 0.9))
        }
        val best = (from..to).maxByOrNull(::score) ?: return null
        if (match[best] <= 0.0) return null
        // Between hops: where a curve through the best and its neighbours peaks.
        val l = if (best > from) match[best - 1] else match[best]
        val r = match[best + 1]
        val bend = l - 2 * match[best] + r
        return best + if (bend < 0) (0.5 * (l - r) / bend).coerceIn(-0.5, 0.5) else 0.0
    }

    /** The beats about [period] apart that fall on the most jumps. */
    private fun follow(onset: DoubleArray, period: Double): List<Int> {
        val soft = smooth(onset)
        val n = soft.size
        val total = DoubleArray(n)
        val back = IntArray(n) { -1 }
        val near = (period * 0.5).roundToInt().coerceAtLeast(1)
        val far = (period * 2.0).roundToInt()
        for (i in 0 until n) {
            var best = 0.0
            for (j in max(0, i - far)..(i - near)) {
                val off = ln((i - j) / period)
                val s = total[j] - STEADY * off * off
                if (s > best) {
                    best = s
                    back[i] = j
                }
            }
            total[i] = soft[i] + best
        }
        // The best ending in the last stretch, then back from there.
        var i = (max(0, n - period.roundToInt() - 1) until n).maxByOrNull { total[it] } ?: return emptyList()
        val beats = mutableListOf<Int>()
        while (i >= 0) {
            beats += i
            i = back[i]
        }
        return beats.asReversed()
    }

    private fun smooth(x: DoubleArray): DoubleArray {
        val k = doubleArrayOf(0.1, 0.35, 0.75, 1.0, 0.75, 0.35, 0.1)
        return DoubleArray(x.size) { i -> k.indices.sumOf { j -> (i + j - 3).let { if (it in x.indices) x[it] * k[j] else 0.0 } } }
    }

    /**
     * Where beats of a song playing as [track] fall on the design, up to [endMs].
     */
    fun onDesign(track: AudioTrack, songMs: Long, endMs: Long): List<Long> {
        val to = (track.trimEndMs ?: songMs).coerceAtMost(songMs)
        return track.beats.filter { it in track.trimStartMs until to }.map { it - track.trimStartMs + track.startMs }.filter { it in 0L..endMs }
    }

    /** The one of [beats] nearest [ms], when it's within [within]. */
    fun nearest(beats: List<Long>, ms: Long, within: Long): Long? = beats.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= within }
}
