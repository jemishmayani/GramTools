package com.insula.gramtools.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Made-up songs, played as real sound: sections of chords with a tune, bass and drums, at 120 beats a minute. */
class SongMomentsTest {
    private class Section(val name: String, val bars: Int, val chords: List<Int>, val gain: Double, val drums: Boolean = true, val bright: Boolean = false, val tune: Int = 0)

    private val rate = 22_050
    private val bar = 2.0 // seconds: four beats at 120 a minute

    private class Made(val sound: SongSound, val starts: Map<String, List<Long>>)

    private fun play(sections: List<Section>, seed: Int = 3): Made {
        val r = Random(seed)
        val total = sections.sumOf { it.bars } * bar
        val out = FloatArray((total * rate).toInt())
        val starts = mutableMapOf<String, MutableList<Long>>()
        var at = 0.0
        fun hz(note: Int) = 440.0 * 2.0.pow((note - 69) / 12.0)
        fun tone(from: Double, seconds: Double, note: Int, gain: Double, harmonics: Int) {
            val a = (from * rate).toInt()
            val n = (seconds * rate).toInt()
            for (i in 0 until n) {
                if (a + i >= out.size) break
                val t = i.toDouble() / rate
                val shape = (1 - exp(-t * 60)) * exp(-t * 1.2) * (1 - (i.toDouble() / n).pow(8))
                var v = 0.0
                for (h in 1..harmonics) v += sin(2 * PI * hz(note) * h * t) / h
                out[a + i] += (v * shape * gain).toFloat()
            }
        }
        for (s in sections) {
            starts.getOrPut(s.name) { mutableListOf() } += (at * 1000).toLong()
            for (b in 0 until s.bars) {
                val root = s.chords[b % s.chords.size]
                val from = at + b * bar
                val minor = root in listOf(57, 52, 50)
                for (k in listOf(0, if (minor) 3 else 4, 7)) tone(from, bar, root + k, 0.10 * s.gain, if (s.bright) 8 else 2)
                for (q in 0 until 4) tone(from + q * 0.5, 0.5, root - 24, 0.22 * s.gain, 3)
                if (s.tune > 0) for (q in 0 until 4) tone(from + q * 0.5, 0.45, root + listOf(12, 16, 19, 14)[(q + s.tune * b) % 4], 0.14 * s.gain, 6)
                if (s.drums) for (q in 0 until 4) {
                    val a = ((from + q * 0.5) * rate).toInt()
                    for (i in 0 until rate / 8) if (a + i < out.size) {
                        val t = i.toDouble() / rate
                        out[a + i] += (0.4 * s.gain * (if (q % 2 == 0) sin(2 * PI * 60 * t) else r.nextDouble(-0.7, 0.7)) * exp(-t * 25)).toFloat()
                    }
                }
            }
            at += s.bars * bar
        }
        for (i in out.indices) out[i] = (out[i] + r.nextDouble(-0.001, 0.001)).toFloat().coerceIn(-1f, 1f)
        val songMs = (total * 1000).toLong()
        val ear = SongListener(songMs)
        // In pieces, as a decoder gives it.
        var i = 0
        while (i < out.size) {
            val n = minOf(1024, out.size - i)
            ear.hear(out.copyOfRange(i, i + n), n, (i * 1_000_000L) / rate, rate)
            i += n
        }
        return Made(ear.heard()!!, starts)
    }

    private val verse = listOf(57, 53, 48, 55)
    private val chorus = listOf(53, 55, 57, 48)

    private fun pop(verseGain: Double, chorusGain: Double, bridgeGain: Double, chorusChords: List<Int> = chorus) = listOf(
        Section("intro", 4, verse, verseGain * 0.5, drums = false),
        Section("verse", 8, verse, verseGain), Section("chorus", 8, chorusChords, chorusGain, bright = true, tune = 1),
        Section("verse", 8, verse, verseGain), Section("chorus", 8, chorusChords, chorusGain, bright = true, tune = 1),
        Section("bridge", 8, listOf(50, 52, 46, 51), bridgeGain, tune = 3),
        Section("chorus", 8, chorusChords, chorusGain, bright = true, tune = 1), Section("outro", 4, verse, verseGain * 0.4, drums = false),
    )

    private fun Made.startsAt(ms: Long, name: String, within: Long = 300L) = starts.getValue(name).any { abs(it - ms) <= within }

    @Test
    fun theChorusIsTheBestPart() {
        val song = play(pop(0.45, 0.8, 0.5))
        for (part in listOf(7_000L, 15_000L)) {
            val m = SongMoments.find(song.sound, part)
            println("part $part: $m of ${song.starts}")
            assertEquals(SongMoment.Kind.BEST, m[0].kind)
            assertTrue(song.startsAt(m[0].startMs, "chorus"), "starts as a chorus does: $m")
            assertEquals(3, m[0].times)
            assertTrue(m.none { it.kind == SongMoment.Kind.ENERGY }, "the loudest part is the chorus again: $m")
        }
    }

    /** The loudest stretch is a bridge that's never heard again: loudness alone would take it. */
    @Test
    fun aLoudBridgeIsNotTheBestPart() {
        val song = play(pop(0.45, 0.6, 0.75))
        val m = SongMoments.find(song.sound, 15_000L)
        println("loud bridge: $m of ${song.starts}")
        assertTrue(song.startsAt(SongAnalysis.highlights(song.sound.peaks, song.sound.songMs, 15_000L)[0], "bridge", 2_000L), "by loudness it was the bridge")
        assertTrue(song.startsAt(m[0].startMs, "chorus"), "$m")
        assertTrue(m.any { it.kind == SongMoment.Kind.ENERGY && song.startsAt(it.startMs, "bridge", 2_500L) }, "the bridge is offered as the loudest: $m")
    }

    /** Verse and chorus on the same chords, nearly as loud: only the sound tells them apart. */
    @Test
    fun theSameChordsAllThrough() {
        val song = play(pop(0.55, 0.62, 0.5, chorusChords = verse))
        val m = SongMoments.find(song.sound, 15_000L)
        println("same chords: $m of ${song.starts}")
        assertTrue(song.startsAt(m[0].startMs, "chorus"), "$m")
    }

    @Test
    fun theBuildUpLiftsInsideThePart() {
        val song = play(listOf(
            Section("calm", 16, verse, 0.2, drums = false), Section("drop", 16, chorus, 0.8, bright = true, tune = 1),
            Section("calm", 8, verse, 0.2, drums = false), Section("drop", 16, chorus, 0.8, bright = true, tune = 1),
        ))
        val m = SongMoments.find(song.sound, 15_000L)
        println("drop: $m of ${song.starts}")
        assertTrue(song.startsAt(m[0].startMs, "drop"), "$m")
        val build = m.first { it.kind == SongMoment.Kind.BUILD }
        assertTrue(song.startsAt(build.startMs + build.liftMs, "drop"), "$m")
        assertTrue(build.liftMs in 3_000L..9_000L)
        val calm = m.first { it.kind == SongMoment.Kind.CALM }
        assertTrue(song.starts.getValue("drop").none { calm.startMs in it - 14_000L..it + 15_000L }, "calm all through: $m")
    }

    @Test
    fun partsStayInsideTheSongAndApart() {
        val song = play(pop(0.45, 0.8, 0.5))
        for (part in listOf(1_000L, 5_000L, 30_000L, 60_000L)) {
            val m = SongMoments.find(song.sound, part)
            assertTrue(m.isNotEmpty() && m.all { it.startMs >= 0 && it.startMs + part <= song.sound.songMs }, "$part: $m")
            assertEquals(m.size, m.map { it.kind }.toSet().size)
        }
        assertEquals(emptyList(), SongMoments.find(song.sound, song.sound.songMs))
    }

    @Test
    fun soundWithNothingInIt() {
        val ear = SongListener(20_000L)
        assertEquals(null, ear.heard())
        for (i in 0 until 20) ear.hear(FloatArray(8_000), 8_000, i * 1_000_000L, 8_000)
        val quiet = ear.heard()!!
        assertTrue(quiet.beats.isEmpty())
        assertTrue(SongMoments.find(quiet, 5_000L).all { it.startMs in 0L..15_000L })
    }
}
