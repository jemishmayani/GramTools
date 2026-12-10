package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SongAnalysisTest {
    @Test
    fun loudnessShowsQuietAndLoudPartsApart() {
        // Three slots at full, half and a tenth of the amplitude; one slot with nothing decoded.
        val amp = doubleArrayOf(1.0, 0.5, 0.1, 0.0)
        val counts = intArrayOf(10, 10, 10, 0)
        val sums = DoubleArray(4) { i -> amp[i] * amp[i] * counts[i] }
        val l = SongAnalysis.loudness(sums, counts)
        // The scale runs from 3 dB under the quietest stretch (-20 dB) to the loudest: 23 dB.
        assertEquals(1f, l[0], 0.001f)
        assertEquals(0.739f, l[1], 0.01f, "half the amplitude is 6 dB down")
        assertEquals(0.13f, l[2], 0.01f, "a tenth is 20 dB down")
        assertEquals(l[2], l[3], "a gap takes the slot before it")
        assertTrue(l.all { it in 0f..1f })
    }

    @Test
    fun aLoudlyMasteredSongStillShowsItsQuieterVerses() {
        // A verse only 4 dB under the chorus (amplitude 0.63): still clearly lower, not a flat wall.
        val amp = DoubleArray(20) { i -> if (i < 10) 0.63 else 1.0 }
        val l = SongAnalysis.loudness(DoubleArray(20) { amp[it] * amp[it] }, IntArray(20) { 1 })
        assertTrue(l[0] < 0.75f, "verse ${l[0]}")
        assertEquals(1f, l[19], 0.001f)
    }

    @Test
    fun silenceStillDrawsALine() {
        val l = SongAnalysis.loudness(doubleArrayOf(1.0, 0.0), intArrayOf(1, 1))
        assertTrue(l[1] > 0f)
    }

    @Test
    fun theLoudestStretchIsTheFirstHighlight() {
        // A 180 s song, one slot a second: quiet, with a loud chorus from 60 s to 90 s and a smaller lift at 130 s.
        val l = FloatArray(180) { s ->
            when (s) {
                in 60 until 90 -> 0.9f
                in 130 until 145 -> 0.7f
                else -> 0.3f
            }
        }
        val h = SongAnalysis.highlights(l, 180_000, 15_000)
        assertEquals(3, h.size)
        assertTrue(h[0] in 58_000L..62_000L, "starts as the chorus comes in, was ${h[0]}")
        assertTrue(h.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) >= 11_000L }, "spread out: $h")
        assertTrue(h.any { it in 125_000L..135_000L }, "the smaller lift too: $h")
    }

    @Test
    fun noHighlightsWhenThePartIsTheWholeSong() {
        assertEquals(emptyList(), SongAnalysis.highlights(FloatArray(10) { 0.5f }, 10_000, 10_000))
        assertEquals(emptyList(), SongAnalysis.highlights(FloatArray(0), 10_000, 2_000))
    }
}
