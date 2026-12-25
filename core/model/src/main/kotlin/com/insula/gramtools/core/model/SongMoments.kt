package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A part of a song worth using: where it starts, and what makes it so. */
data class SongMoment(val startMs: Long, val kind: Kind, /** For [Kind.BEST]: how often the song plays it. */ val times: Int = 1, /** For [Kind.BUILD]: how long after the start it lifts. */ val liftMs: Long = 0L) {
    enum class Kind { BEST, BUILD, ENERGY, CALM }
}

/**
 * Finds the parts of a song worth using, a different kind each: the part the song comes back to
 * (its chorus or hook, told by its notes and sound returning, not only by being loud), the biggest
 * lift with the quiet just before it, the loudest stretch and the gentlest. Each starts as
 * something comes in, on a beat when the song has them.
 */
object SongMoments {
    private const val STEP = SongSound.STEP_MS

    /** Up to four moments for a [partMs]-long part, the best first; none when the part is nearly the whole song. */
    fun find(song: SongSound, partMs: Long): List<SongMoment> {
        val n = minOf(song.level.size, song.notes.size, song.tone.size)
        if (partMs <= 0L || song.songMs < partMs + 2 * STEP || n < 8) return emptyList()
        // Judged over up to 12 seconds: a longer part still has to start well, and a short one be part of something.
        val w = (partMs.coerceIn(4_000L, 12_000L) / STEP).toInt().coerceAtMost(n / 2)
        val latest = ((song.songMs - partMs) / STEP).toInt().coerceIn(0, n - w)
        val level = Averages(FloatArray(n) { song.level[it].coerceAtLeast(-60f) })
        val loud = FloatArray(latest + 1) { level.over(it, it + w) }
        val loudest = loud.max()
        val range = (loudest - loud.min()).coerceAtLeast(MIN_RANGE_DB)
        val fours = (LIFT_MS / STEP).toInt()
        fun lift(i: Int): Float = if (i < 2) 0f else level.over(i, i + fours) - level.over(i - fours, i)
        val notes = centered(song.notes, n, each = false)
        val tone = centered(song.tone, n, each = true)
        val returns = returns(notes, tone, n, w)
        val most = returns.maxOf { it.strength }.coerceAtLeast(1f)

        val score = FloatArray(latest + 1) { i ->
            RETURN_SHARE * returns[i].strength / most +
                LOUD_SHARE * (1f - (loudest - loud[i]) / range) +
                LIFT_SHARE * (lift(i) / LIFT_DB).coerceIn(0f, 1f)
        }
        val found = mutableListOf<SongMoment>()
        val apart = max(partMs * 6 / 10, 3_000L)
        fun free(ms: Long) = found.none { abs(it.startMs - ms) < apart }
        fun on(i: Int) = comesIn(song, i * STEP).coerceIn(0L, song.songMs - partMs)

        val best = score.indices.maxBy { score[it] }
        found += SongMoment(on(best), SongMoment.Kind.BEST, times = returns[best].times)

        // The biggest lift, shown with some of the quiet before it.
        (2..latest).sortedByDescending { lift(it) }.take(1).filter { lift(it) >= MIN_LIFT_DB }.forEach { i ->
            val at = comesIn(song, i * STEP)
            val before = (partMs * 4 / 10).coerceAtMost(8_000L)
            val start = onBeat(song, at - before).coerceIn(0L, song.songMs - partMs)
            if (at - start >= 1_000L && found.none { abs(it.startMs - start) < 1_000L }) found += SongMoment(start, SongMoment.Kind.BUILD, liftMs = at - start)
        }
        // The loudest stretch, when it isn't the best part over again; as it comes in, not halfway.
        val again = BooleanArray(n) { t -> (best until best + w).any { alike(notes, tone, t, it) >= SAME } }
        loud.indices.filter { i -> (i until i + w).count { again[it] } < w * 4 / 10 }
            .sortedByDescending { loud[it] + (lift(it) / LIFT_DB).coerceIn(0f, 1f) }.firstOrNull { loud[it] > loudest - ENERGY_DB && free(it * STEP) }
            ?.let { i -> on(i).takeIf(::free)?.let { found += SongMoment(it, SongMoment.Kind.ENERGY) } }
        // The gentlest stretch that isn't silence, clearly under the loudest for all of the part.
        val whole = (partMs / STEP).toInt().coerceIn(1, n)
        loud.indices.filter { i ->
            val steps = i until minOf(n, i + whole)
            free(i * STEP) && steps.all { song.level[it] > loudest - SILENT_DB } && steps.step(2).all { level.over(it, it + 4) < loudest - CALM_DB }
        }.minByOrNull { level.over(it, it + whole) }
            ?.let { i -> onBeat(song, i * STEP).coerceIn(0L, song.songMs - partMs).takeIf(::free)?.let { found += SongMoment(it, SongMoment.Kind.CALM) } }
        return found
    }

    private class Return(val strength: Float, val times: Int)

    /** For each stretch of [w] steps: how clearly the song comes back to it, and how often it plays. */
    private fun returns(notes: Array<FloatArray>, tone: Array<FloatArray>, n: Int, w: Int): List<Return> {
        val m = n - w + 1
        // How alike every two stretches are: each step of one against the same step of the other.
        val like = Array(m) { FloatArray(m) }
        for (lag in w until n) {
            var sum = 0f
            for (i in 0 until n - lag) {
                sum += alike(notes, tone, i, i + lag)
                if (i >= w) sum -= alike(notes, tone, i - w, i - w + lag)
                val s = i - w + 1
                if (s >= 0 && s + lag < m) {
                    like[s][s + lag] = sum / w
                    like[s + lag][s] = sum / w
                }
            }
        }
        var total = 0.0
        var squares = 0.0
        var count = 0
        for (i in 0 until m) for (j in i + w until m) {
            total += like[i][j]
            squares += like[i][j] * like[i][j]
            count++
        }
        if (count == 0) return List(m) { Return(0f, 1) }
        val mean = total / count
        val spread = sqrt((squares / count - mean * mean).coerceAtLeast(1e-6)).coerceAtLeast(0.05)
        val least = max(ALIKE.toDouble(), mean + spread * CLEARLY)
        return List(m) { i ->
            // The best places it returns to, a stretch apart from each other.
            val row = like[i]
            val taken = mutableListOf<Int>()
            var strength = 0.0
            for (j in (0 until m).filter { abs(it - i) >= w && row[it] >= least }.sortedByDescending { row[it] }) {
                if (taken.any { abs(it - j) < w }) continue
                taken += j
                if (taken.size <= MOST_RETURNS) strength += row[j]
                if (taken.size == MOST_PLAYS) break
            }
            // One chorus holding a short part twice is still one chorus.
            val plays = (taken + i).sorted()
            Return(strength.toFloat(), 1 + plays.zipWithNext().count { (a, b) -> b - a > w * 5 / 4 })
        }
    }

    /** From -1 (nothing alike) to 1: half for the notes, half for how the sound is spread. */
    private fun alike(notes: Array<FloatArray>, tone: Array<FloatArray>, a: Int, b: Int): Float {
        var x = 0f
        var y = 0f
        for (k in notes[a].indices) x += notes[a][k] * notes[b][k]
        for (k in tone[a].indices) y += tone[a][k] * tone[b][k]
        return (x + y) / 2f
    }

    /**
     * Each step less the song's average, as long as 1, over two seconds: what sets it apart from the
     * rest of the song. With [each], every value counts by how much it varies.
     */
    private fun centered(all: Array<FloatArray>, n: Int, each: Boolean): Array<FloatArray> {
        val size = all[0].size
        val unit = Array(n) { i ->
            val length = sqrt(all[i].sumOf { (it * it).toDouble() }).toFloat()
            if (each || length <= 0f) all[i].copyOf() else FloatArray(size) { all[i][it] / length }
        }
        val mean = FloatArray(size) { k -> (unit.sumOf { it[k].toDouble() } / n).toFloat() }
        val spread = FloatArray(size) { k -> if (each) sqrt(unit.sumOf { ((it[k] - mean[k]) * (it[k] - mean[k])).toDouble() } / n).toFloat().coerceAtLeast(1f) else 1f }
        val off = Array(n) { i -> FloatArray(size) { k -> (unit[i][k] - mean[k]) / spread[k] } }
        return Array(n) { i ->
            val a = max(0, i - 1)
            val b = minOf(n, i + 3)
            val v = FloatArray(size) { k -> var s = 0f; for (t in a until b) s += off[t][k]; s }
            val length = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            if (length > 1e-6f) for (k in v.indices) v[k] /= length
            v
        }
    }

    /** Where, near [ms], the sound comes in most: on a beat when there are beats, a hair before it. */
    private fun comesIn(song: SongSound, ms: Long): Long {
        val hop = SongBeats.HOP_MS
        val e = Averages(FloatArray(song.energy.size) { ln(1e-7f + song.energy[it]) })
        val near = song.beats.filter { abs(it - ms) <= NEAR_MS }.ifEmpty { (ms - NEAR_MS..ms + NEAR_MS step 50L).toList() }.filter { it in 0L..song.songMs }
        val second = (1_000 / hop).toInt()
        val at = near.maxByOrNull { t ->
            val i = (t / hop).roundToInt()
            if (i < second / 2) 0f else e.over(i, i + second) - e.over(i - second, i) - abs(t - ms) / NEAR_MS.toFloat() * 0.1f
        } ?: ms
        return (at - EARLY_MS).coerceAtLeast(0L)
    }

    private fun onBeat(song: SongSound, ms: Long): Long =
        ((song.beats.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= NEAR_MS } ?: ms) - EARLY_MS).coerceAtLeast(0L)

    /** Averages of any stretch, quickly. */
    private class Averages(values: FloatArray) {
        private val sum = DoubleArray(values.size + 1).also { s -> for (i in values.indices) s[i + 1] = s[i] + values[i] }
        fun over(from: Int, to: Int): Float {
            val a = from.coerceIn(0, sum.size - 1)
            val b = to.coerceIn(0, sum.size - 1)
            return if (b <= a) sum.let { ((it[minOf(a + 1, it.size - 1)] - it[minOf(a, it.size - 2)])).toFloat() } else ((sum[b] - sum[a]) / (b - a)).toFloat()
        }
    }

    private const val RETURN_SHARE = 0.45f
    private const val LOUD_SHARE = 0.35f
    private const val LIFT_SHARE = 0.2f
    private const val LIFT_MS = 4_000L
    private const val LIFT_DB = 6f
    private const val MIN_LIFT_DB = 3f
    private const val MIN_RANGE_DB = 4f
    private const val ENERGY_DB = 2f
    private const val CALM_DB = 4f
    private const val SILENT_DB = 35f
    private const val NEAR_MS = 1_500L

    /** A part starts this much before its beat, so the beat isn't clipped. */
    private const val EARLY_MS = 20L

    /** How alike two stretches must be to be the same music, and how much more than the song's usual. */
    private const val ALIKE = 0.45f

    /** How alike two moments must be to be the same music. */
    private const val SAME = 0.7f
    private const val CLEARLY = 0.8

    /** Returns beyond this don't make a part better: a loop would beat every chorus. */
    private const val MOST_RETURNS = 3
    private const val MOST_PLAYS = 24
}
