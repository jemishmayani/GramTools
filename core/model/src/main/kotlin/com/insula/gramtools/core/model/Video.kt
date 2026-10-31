package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * v20: what plays of a video clip in a layer. The layer's time on screen is its animation window
 * (start to end); inside it, the clip plays from [trimStartMs] at [speed], looping to fill the
 * time when [loop] is on, otherwise holding its last frame.
 */
@Serializable
data class VideoClip(
    val trimStartMs: Long = 0,
    /** Where the clip stops; null = its end. */
    val trimEndMs: Long? = null,
    val speed: Float = 1f,
    /** Clip sound, 0..1. */
    val volume: Float = 1f,
    val muted: Boolean = false,
    val loop: Boolean = false,
) {
    init {
        require(trimStartMs >= 0) { "Trim start cannot be negative" }
        require(trimEndMs == null || trimEndMs > trimStartMs) { "Trim end must come after its start" }
        require(speed in MIN_SPEED..MAX_SPEED) { "Speed must be between $MIN_SPEED and $MAX_SPEED" }
    }

    /** The part of a [clipMs]-long clip that plays, in clip time. */
    fun usedMs(clipMs: Long): Long = ((trimEndMs ?: clipMs).coerceAtMost(clipMs) - trimStartMs).coerceAtLeast(1L)

    /** How long the used part takes to play at this speed. */
    fun playMs(clipMs: Long): Long = (usedMs(clipMs) / speed).toLong().coerceAtLeast(1L)

    /** The clip moment (ms into the file) shown [localMs] after the layer appears. */
    fun sourceAt(localMs: Long, clipMs: Long): Long {
        val used = usedMs(clipMs)
        val advanced = (localMs.coerceAtLeast(0L) * speed).toLong()
        val within = if (loop) advanced % used else advanced.coerceAtMost(used - 1L)
        return trimStartMs + within
    }

    companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}

/** v20: a music track under the design. */
@Serializable
data class AudioTrack(
    val id: String,
    val assetId: String,
    /** Where on the design it starts. */
    val startMs: Long = 0,
    /** The part of the song used. */
    val trimStartMs: Long = 0,
    val trimEndMs: Long? = null,
    /** 0..1 */
    val volume: Float = 1f,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    /** Lower the music while clips with sound play. */
    val duckUnderClips: Boolean = true,
) {
    init {
        require(startMs >= 0 && trimStartMs >= 0 && fadeInMs >= 0 && fadeOutMs >= 0) { "Times cannot be negative" }
        require(trimEndMs == null || trimEndMs > trimStartMs) { "Trim end must come after its start" }
    }

    /** How long the music plays (the used part of a [songMs]-long song). */
    fun playMs(songMs: Long): Long = ((trimEndMs ?: songMs).coerceAtMost(songMs) - trimStartMs).coerceAtLeast(0L)

    /**
     * The music's loudness (0..1) at design moment [timeMs]: its volume shaped by the fades,
     * lowered to [DUCKED] of it while clip sound plays ([clipSound]); 0 outside its time.
     */
    fun loudnessAt(timeMs: Long, songMs: Long, clipSound: Boolean): Float {
        val local = timeMs - startMs
        val length = playMs(songMs)
        if (local < 0L || local >= length) return 0f
        var k = volume.coerceIn(0f, 1f)
        if (fadeInMs > 0L && local < fadeInMs) k *= local.toFloat() / fadeInMs
        if (fadeOutMs > 0L && length - local < fadeOutMs) k *= (length - local).toFloat() / fadeOutMs
        if (duckUnderClips && clipSound) k *= DUCKED
        return k
    }

    companion object {
        /** How loud music stays under clip sound. */
        const val DUCKED = 0.3f
    }
}
