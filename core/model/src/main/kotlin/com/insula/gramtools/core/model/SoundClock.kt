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

    /**
     * How far the playhead (at [playheadMs]) moves on in a frame [frameMs] long, with the sound heard
     * at [soundMs] (both on the design's time): a little faster or slower than the clock until they
     * meet, which isn't seen, and never backwards.
     */
    fun step(frameMs: Long, playheadMs: Long, soundMs: Long): Long {
        val ahead = soundMs - playheadMs
        if (abs(ahead) > JUMP_MS) return frameMs
        val most = frameMs / 2
        return frameMs + (ahead / 8).coerceIn(-most, most)
    }

    /** True when the playhead went from [fromMs] to [toMs] in one frame on purpose (the design began again, say). */
    fun jumped(fromMs: Long, toMs: Long): Boolean = toMs < fromMs || toMs - fromMs > JUMP_MS
}
