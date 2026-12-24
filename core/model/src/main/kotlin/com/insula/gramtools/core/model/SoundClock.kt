package com.insula.gramtools.core.model

import kotlin.math.abs

/**
 * Keeps the editor's playhead with the sound while a design plays. Sound can't be nudged without a
 * gap that's heard, and it reaches wireless headphones a fifth of a second or more late, so the
 * playhead follows the sound rather than the other way round.
 */
object SoundClock {
    /** Further apart than this, the playhead was moved on purpose: the sound has to go to it. */
    const val JUMP_MS = 1_000L

    /** Closer than this, a picture and its sound are seen and heard as together. */
    const val NEAR_MS = 30L

    /**
     * How far the playhead (at [playheadMs]) moves on in a frame [frameMs] long, with the sound heard
     * at [soundMs] (both on the design's time). Within [NEAR_MS] of each other they're together, and
     * the playhead keeps the clock's own even pace: the small unevenness of what a player reports would
     * show as shaking. Further apart, it goes a little faster or slower until they are, never backwards.
     */
    fun step(frameMs: Long, playheadMs: Long, soundMs: Long): Long {
        val ahead = soundMs - playheadMs
        if (abs(ahead) > JUMP_MS) return frameMs
        val apart = if (ahead > NEAR_MS) ahead - NEAR_MS else if (ahead < -NEAR_MS) ahead + NEAR_MS else return frameMs
        val most = (frameMs / 3).coerceAtLeast(1L)
        return frameMs + (apart / 12).coerceIn(-most, most)
    }

    /** True when the playhead went from [fromMs] to [toMs] in one frame on purpose (the design began again, say). */
    fun jumped(fromMs: Long, toMs: Long): Boolean = toMs < fromMs || toMs - fromMs > JUMP_MS
}
