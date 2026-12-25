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
    fun aSongLoudFromStartToEndIsStillDrawnWithAShape() {
        // Nearly the same loudness all through: 0.90 to 0.99.
        val loud = FloatArray(100) { 0.9f + (it % 10) * 0.01f }
        val drawn = SongAnalysis.drawn(loud)
        assertTrue(drawn.max() - drawn.min() > 0.5f, "from ${drawn.min()} to ${drawn.max()}")
        // Louder is never drawn lower, the same is drawn the same, and nothing leaves the scale.
        for (i in 1..9) assertTrue(drawn[i] > drawn[i - 1])
        assertEquals(drawn[3], drawn[53])
        assertTrue(drawn.all { it in 0f..1f })
        assertEquals(3, SongAnalysis.drawn(floatArrayOf(0.5f, 0.5f, 0.5f)).size)
        assertEquals(1, SongAnalysis.drawn(floatArrayOf(0.4f)).size)
    }
}
