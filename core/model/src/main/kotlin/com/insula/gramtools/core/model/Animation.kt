package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * v19: how a layer animates. Presets are stored as a description (which preset, how fast, after
 * how long), not baked into keyframes, so they can be changed later and stay right when the
 * design's length changes. They are applied on top of the layer at draw time; the layer itself
 * (position, style) is never edited by them.
 */
@Serializable
data class LayerAnimation(
    /** Plays from [startMs]: the layer arrives and ends at rest. */
    val enter: Motion? = null,
    /** Plays up to the layer's end: the layer starts at rest and leaves. */
    val exit: Motion? = null,
    /** Repeats while the layer is on screen. */
    val loop: Motion? = null,
    /** When the layer appears, from the design's start. */
    val startMs: Long = 0,
    /** When it disappears; null = at the design's end. */
    val endMs: Long? = null,
    /** v22: how far into its cycle [loop] is when the layer appears, so a layer cut in two carries on moving. */
    val loopOffsetMs: Long = 0,
) {
    init {
        require(startMs >= 0 && loopOffsetMs >= 0) { "Start cannot be negative" }
        require(endMs == null || endMs > startMs) { "End must come after start" }
    }

    val isEmpty: Boolean get() = enter == null && exit == null && loop == null && startMs == 0L && endMs == null
}

/** One preset motion: which one, its timing and its few settings. */
@Serializable
data class Motion(
    /** Preset id, e.g. "rise", "pop", "typewriter", "float". */
    val preset: String,
    val durationMs: Long = 600,
    val delayMs: Long = 0,
    val easing: Easing = Easing.SMOOTH,
    /** For presets that travel (rise, slide, wipe, spin): which way the layer moves; null = the preset's own. */
    val direction: MotionDirection? = null,
    /** Distance, zoom or wobble amount, 0..2 (1 = the preset's natural amount). */
    val strength: Float = 1f,
    /** For text: animate letter by letter, word by word or line by line; null = the whole layer. */
    val by: TextSplit? = null,
    /** How much the letters, words or lines overlap: 0 = one after another, 1 = all together. */
    val stagger: Float = 0.5f,
) {
    init {
        require(durationMs > 0) { "Duration must be positive" }
        require(delayMs >= 0) { "Delay cannot be negative" }
    }
}

@Serializable
enum class MotionDirection { UP, DOWN, LEFT, RIGHT }

@Serializable
enum class TextSplit { LETTER, WORD, LINE }
