package com.insula.gramtools.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a song sounds like, heard once from start to end: its [peaks] for drawing, its [beats] and,
 * every [STEP_MS], how loud it is ([level], in decibels), which notes sound ([notes], 12 a step) and
 * how the sound is spread from bass to treble ([tone], [BANDS] a step). [SongMoments] reads the
 * parts worth using from it.
 */
class SongSound(
    val songMs: Long,
    val peaks: FloatArray,
    val beats: List<Long>,
    val level: FloatArray,
    val notes: Array<FloatArray>,
    val tone: Array<FloatArray>,
    /** Loudness (sum of squares per sample) every [SongBeats.HOP_MS]: where exactly a part comes in. */
    val energy: FloatArray,
) {
    companion object {
        const val STEP_MS = 500L
        const val BANDS = 6

        /** How much of a very long recording is listened to for its notes and parts. */
        const val MOST_MS = 720_000L

        /** Points in [peaks]. */
        const val POINTS = 1000
    }
}

/**
 * Hears a [songMs]-long song a piece at a time ([hear]), then tells what it sounds like ([heard]).
 * The decoder gives the pieces; nothing here knows about files.
 */
class SongListener(private val songMs: Long) {
    private val sums = DoubleArray(SongSound.POINTS)
    private val counts = IntArray(SongSound.POINTS)
    private val hops = (songMs / SongBeats.HOP_MS).toInt() + 2
    private val energy = FloatArray(hops)
    private val low = FloatArray(hops)
    private var last = -1

    // Everything above the bass and the kick drum taken out, by the same soft filter twice.
    private var bassA = 0.0
    private var bassB = 0.0

    // The song at about 11 kHz: enough for the notes, and a quarter of the work.
    private val smallMs = songMs.coerceAtMost(SongSound.MOST_MS)
    private var small = FloatArray((smallMs * SMALL_HZ / 1000L).toInt() + SIZE)
    private var smallCount = 0
    private var smallRate = SMALL_HZ.toDouble()
    private var softA = 0.0
    private var softB = 0.0
    private var gathered = 0.0
    private var gatheredCount = 0

    /** The next [count] samples, -1 to 1, one channel, [rate] a second, starting [startUs] into the song. */
    fun hear(mono: FloatArray, count: Int, startUs: Long, rate: Int) {
        if (count <= 0 || rate <= 0) return
        val bass = 1.0 - exp(-2.0 * PI * BASS_HZ / rate)
        val soft = 1.0 - exp(-2.0 * PI * SOFT_HZ / rate)
        val perHop = rate * SongBeats.HOP_MS / 1000.0
        val first = startUs / 1_000_000.0 * rate
        val total = songMs / 1000.0 * rate
        val every = (rate.toDouble() / SMALL_HZ).roundToInt().coerceAtLeast(1)
        smallRate = rate.toDouble() / every
        for (f in 0 until count) {
            val v = mono[f].toDouble()
            bassA += bass * (v - bassA)
            bassB += bass * (bassA - bassB)
            softA += soft * (v - softA)
            softB += soft * (softA - softB)
            val at = first + f
            val slot = (at / total * SongSound.POINTS).toInt().coerceIn(0, SongSound.POINTS - 1)
            sums[slot] += v * v
            counts[slot]++
            val hop = (at / perHop).toInt()
            if (hop in 0 until hops) {
                energy[hop] += (v * v / perHop).toFloat()
                low[hop] += (bassB * bassB / perHop).toFloat()
                last = max(last, hop)
            }
            if (at / rate * 1000.0 > smallMs) continue
            gathered += softB
            if (++gatheredCount == every) {
                if (smallCount == small.size) small = small.copyOf(small.size * 2)
                small[smallCount++] = (gathered / every).toFloat()
                gathered = 0.0
                gatheredCount = 0
            }
        }
    }

    /** What was heard, or null when nothing was. */
    fun heard(): SongSound? {
        if (last < 0) return null
        val e = energy.copyOf(last + 1)
        val perStep = (SongSound.STEP_MS / SongBeats.HOP_MS).toInt()
        val steps = ((e.size + perStep - 1) / perStep).coerceAtMost((smallMs / SongSound.STEP_MS).toInt() + 1)
        val level = FloatArray(steps) { s ->
            val a = s * perStep
            val b = minOf(e.size, a + perStep)
            (10.0 * ln(1e-9 + (a until b).sumOf { e[it].toDouble() } / (b - a)) / ln(10.0)).toFloat()
        }
        val notes = Array(steps) { FloatArray(12) }
        val tone = Array(steps) { FloatArray(SongSound.BANDS) }
        val fft = Fft(SIZE)
        // Which note and which band each frequency belongs to.
        val hzPer = smallRate / SIZE
        val noteOf = IntArray(SIZE / 2) { k ->
            val hz = k * hzPer
            if (hz < LOWEST_NOTE_HZ || hz > HIGHEST_NOTE_HZ) -1 else ((12.0 * log2(hz / 440.0)).roundToInt() + 1200) % 12
        }
        val bandOf = IntArray(SIZE / 2) { k ->
            val hz = k * hzPer
            if (hz < BAND_EDGES[0]) -1 else BAND_EDGES.indexOfLast { hz >= it }.coerceAtMost(SongSound.BANDS - 1)
        }
        val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / (SIZE - 1))).toFloat() }
        val re = FloatArray(SIZE)
        val im = FloatArray(SIZE)
        for (s in 0 until steps) for (half in 0..1) {
            val from = ((s + half * 0.5) * SongSound.STEP_MS / 1000.0 * smallRate).toInt()
            if (from + SIZE / 2 > smallCount) continue
            for (i in 0 until SIZE) {
                re[i] = if (from + i < smallCount) small[from + i] * window[i] else 0f
                im[i] = 0f
            }
            fft.run(re, im)
            for (k in 1 until SIZE / 2) {
                val power = re[k] * re[k] + im[k] * im[k]
                if (noteOf[k] >= 0) notes[s][noteOf[k]] += sqrt(sqrt(power))
                if (bandOf[k] >= 0) tone[s][bandOf[k]] += power
            }
        }
        for (t in tone) for (b in t.indices) t[b] = (10.0 * ln(1e-6 + t[b]) / ln(10.0)).toFloat()
        return SongSound(songMs, SongAnalysis.loudness(sums, counts), SongBeats.find(e, low.copyOf(last + 1)), level, notes, tone, e)
    }

    private companion object {
        const val BASS_HZ = 150.0
        const val SMALL_HZ = 11_025
        const val SOFT_HZ = 4_500.0
        const val SIZE = 4096
        const val LOWEST_NOTE_HZ = 110.0
        const val HIGHEST_NOTE_HZ = 2_000.0
        val BAND_EDGES = doubleArrayOf(40.0, 150.0, 400.0, 900.0, 1_800.0, 3_200.0)
    }
}

/** A plain fast Fourier transform of [size] (a power of two) values, in place. */
internal class Fft(private val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2.0 * PI * it / size).toFloat() }

    fun run(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var i = 0
            while (i < size) {
                for (k in 0 until half) {
                    val c = cosines[k * step]
                    val s = sines[k * step]
                    val a = i + k
                    val b = a + half
                    val x = re[b] * c + im[b] * s
                    val y = im[b] * c - re[b] * s
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
                i += len
            }
            len *= 2
        }
    }
}
