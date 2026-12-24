package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schema v24: subtitles and the beats of a song. */
class V24Test {
    private val style = TypeStyle(size = 60f, background = TextBackground(Color.Black, padding = 20f))
    private fun line(id: String, from: Long, to: Long, text: String = id) = SubtitleLine(id, text, from, to)

    @Test
    fun theLineOnScreen() {
        val s = Subtitles(listOf(line("a", 100, 900), line("b", 900, 1500), line("empty", 1500, 1800, " ")), style)
        assertNull(s.at(0))
        assertEquals("a", s.at(100)?.id)
        assertEquals("b", s.at(900)?.id)
        assertNull(s.at(1600))
        assertNull(s.at(2500))
        assertNull(s.copy(hidden = true).at(200))
    }

    @Test
    fun aLineStaysOnTheSlideAndShrinksWhenLong() {
        val slide = PixelSize(1080, 1920)
        // As if each letter were half as wide as it's tall.
        fun height(n: TextNode): Float = kotlin.math.ceil(n.text.length * n.style.size * 0.5f / n.size.width) * n.style.size * n.style.lineHeight
        val s = Subtitles(listOf(line("a", 0, 1000)), style, place = 0.95f)
        val low = s.layer(line("a", 0, 1000, "Short"), slide, ::height)
        assertEquals(60f, low.style.size)
        assertTrue(low.transform.position.value.y + low.size.height / 2f + 20f <= 1920f + 0.01f)
        val long = s.layer(line("a", 0, 1000, "words ".repeat(100)), slide, ::height)
        assertTrue(long.style.size < 60f && long.size.height <= 1920 * Subtitles.MOST_SHARE + 0.5f)
    }

    /** Energy per hop of a made-up song: a drum on every beat, over a tone and noise. */
    private fun song(bpm: Double, seconds: Int, offsetMs: Double = 230.0, drift: Double = 0.0, drums: Boolean = true): Pair<Pair<FloatArray, FloatArray>, List<Double>> {
        val r = Random(7)
        val n = (seconds * 1000 / SongBeats.HOP_MS).toInt()
        val beats = mutableListOf<Double>()
        var t = offsetMs
        while (t < seconds * 1000) {
            beats += t
            t += 60_000.0 / (bpm * (1 + drift * t / (seconds * 1000)))
        }
        val e = FloatArray(n) { (0.01 + 0.004 * sin(it / 90.0) + r.nextDouble() * 0.004).toFloat() }
        val low = FloatArray(n) { (0.002 + r.nextDouble() * 0.001).toFloat() }
        if (drums) beats.forEachIndexed { b, at ->
            // Every other beat is softer, and between beats a hi-hat with nothing low in it.
            val loud = if (b % 2 == 0) 0.12f else 0.06f
            for (k in 0 until 12) (at / SongBeats.HOP_MS).toInt().let { i -> if (i + k < n) { e[i + k] += loud * (1 - k / 12f); low[i + k] += loud * 0.7f * (1 - k / 12f) } }
            val half = ((at + 30_000.0 / bpm) / SongBeats.HOP_MS).toInt()
            for (k in 0 until 3) if (half + k < n) e[half + k] += 0.02f
        }
        return (e to low) to beats
    }

    private fun share(found: List<Long>, real: List<Double>): Double = real.count { b -> found.any { abs(it - b) <= 40 } } / real.size.toDouble()

    @Test
    fun beatsAreFoundAtManyTempos() {
        for (bpm in listOf(84.0, 100.0, 120.0, 128.0, 140.0)) {
            val (heard, real) = song(bpm, 40)
            val found = SongBeats.find(heard.first, heard.second)
            assertTrue(share(found, real) > 0.93, "$bpm: ${share(found, real)} of ${real.size}, ${found.size} found")
            assertTrue(abs(found.size - real.size) <= 3, "$bpm: ${found.size} for ${real.size}")
        }
    }

    @Test
    fun beatsFollowASongThatSpeedsUp() {
        val (heard, real) = song(110.0, 60, drift = 0.05)
        val found = SongBeats.find(heard.first, heard.second)
        assertTrue(share(found, real) > 0.9, "${share(found, real)}")
    }

    @Test
    fun noBeatInNoiseOrSilence() {
        val (heard, _) = song(120.0, 30, drums = false)
        assertEquals(emptyList(), SongBeats.find(FloatArray(3000), FloatArray(3000)))
        assertTrue(SongBeats.find(heard.first, heard.second).isEmpty())
        assertEquals(emptyList(), SongBeats.find(FloatArray(100) { 1f }, FloatArray(100) { 1f }))
    }

    @Test
    fun beatsOnTheDesignsOwnTime() {
        val t = AudioTrack("t", "song", startMs = 1000, trimStartMs = 500, trimEndMs = 2600, beats = listOf(0, 500, 1000, 1500, 2000, 2500, 3000))
        assertEquals(listOf(1000L, 1500L, 2000L, 2500L, 3000L), SongBeats.onDesign(t, 60_000, 10_000))
        assertEquals(listOf(1000L, 1500L), SongBeats.onDesign(t, 60_000, 1700))
        assertEquals(1500L, SongBeats.nearest(listOf(1000, 1500, 2000), 1600, 200))
        assertNull(SongBeats.nearest(listOf(1000), 1600, 200))
    }
}
