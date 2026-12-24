package com.insula.gramtools.core.model

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoundClockTest {
    /** Plays [seconds] with the sound [lateMs] behind the playhead at first; the gap at the end. */
    private fun gapAfter(seconds: Int, lateMs: Long, frameMs: Long): Long {
        var playhead = 5_000L
        var sound = playhead - lateMs
        var t = 0L
        while (t < seconds * 1000L) {
            val step = SoundClock.step(frameMs, playhead, sound)
            assertTrue(step in 0..frameMs * 2, "a step of $step")
            playhead += step
            sound += frameMs
            t += frameMs
        }
        return sound - playhead
    }

    @Test
    fun thePlayheadMeetsTheSoundWithinThreeSeconds() {
        for (frame in listOf(8L, 16L, 33L)) for (late in listOf(-400L, -150L, 0L, 90L, 220L, 600L)) {
            assertTrue(abs(gapAfter(3, late, frame)) <= 45L, "$late ms late at $frame ms a frame: ${gapAfter(3, late, frame)}")
        }
    }

    @Test
    fun unevenReportsOfTheSoundDoNotShakeThePlayhead() {
        // What a player says it's at is off by a few ms either way, from one frame to the next.
        var playhead = 1_000L
        var sound = 1_000L
        for (i in 0 until 600) {
            val step = SoundClock.step(16, playhead, sound + listOf(-24L, 9L, 0L, 21L, -13L)[i % 5])
            assertEquals(16L, step, "frame $i")
            playhead += step
            sound += 16
        }
    }

    @Test
    fun soundFarAwayDoesNotPullThePlayhead() {
        assertEquals(16L, SoundClock.step(16, 0, 30_000))
        assertEquals(16L, SoundClock.step(16, 30_000, 0))
    }

    @Test
    fun startingOverIsAJumpButASlowFrameIsNot() {
        assertTrue(SoundClock.jumped(35_990, 0))
        assertTrue(SoundClock.jumped(1_000, 9_000))
        assertFalse(SoundClock.jumped(1_000, 1_016))
        assertFalse(SoundClock.jumped(1_000, 1_600))
        assertFalse(SoundClock.jumped(1_000, 1_000), "waiting for the sound to start")
    }
}
