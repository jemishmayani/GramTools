package com.insula.gramtools.core.export

import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

/**
 * A clip's sound placed on the design: [pcm] (stereo, [SoundMix.RATE], already trimmed and at its
 * speed) playing from frame [startFrame] while the layer is on screen, until [endFrame]; looping
 * when [loop], silent after its end otherwise. [gainAt] is its loudness a number of ms after it starts.
 */
class MixClip(val pcm: ShortBuffer, val startFrame: Long, val endFrame: Long, val loop: Boolean, val gainAt: (localMs: Long) -> Float) {
    /** A clip at one volume, [gain], throughout. */
    constructor(pcm: ShortArray, startFrame: Long, endFrame: Long, loop: Boolean, gain: Float) :
        this(ShortBuffer.wrap(pcm), startFrame, endFrame, loop, { gain })

    val frames: Long = pcm.limit() / 2L
}

/**
 * The music: [pcm] (stereo, trimmed) playing from [startFrame], at loudness [gainAt] for a design
 * moment (ms) and whether a clip's sound is playing then (for ducking).
 */
class MixMusic(val pcm: ShortBuffer, val startFrame: Long, val gainAt: (timeMs: Long, clipSound: Boolean) -> Float) {
    constructor(pcm: ShortArray, startFrame: Long, gainAt: (timeMs: Long, clipSound: Boolean) -> Float) : this(ShortBuffer.wrap(pcm), startFrame, gainAt)

    val frames: Long = pcm.limit() / 2L
}

/** Adds clip sound and music together, the way the editor's preview plays them. Pure, so it's tested on its own. */
object SoundMix {
    /** Sound frames per second (44.1 kHz), two channels each. */
    const val RATE = 44_100
    /** Below this a sum passes untouched; above it, it's eased in so it never clips. */
    private const val KNEE = 0.9f
    /** The loudest a peak can get, just under full scale. */
    private const val CEILING = 0.98f

    fun frameAt(ms: Long): Long = ms * RATE / 1000L

    fun msAt(frame: Long): Long = frame * 1000L / RATE

    /**
     * Mixes design frames [from] until [from] + [count] into [out] (interleaved stereo, 2 × [count]
     * shorts). A clip counts as "playing" for ducking while its layer is on screen, as in the preview.
     */
    fun mix(clips: List<MixClip>, music: MixMusic?, from: Long, count: Int, out: ShortArray) {
        for (i in 0 until count) {
            val f = from + i
            var l = 0f
            var r = 0f
            var clipSound = false
            for (c in clips) {
                if (f < c.startFrame || f >= c.endFrame || c.frames == 0L) continue
                clipSound = true
                val local = f - c.startFrame
                val at = if (c.loop) local % c.frames else local
                if (at >= c.frames) continue
                val g = c.gainAt(msAt(local))
                l += c.pcm[(at * 2).toInt()] / 32768f * g
                r += c.pcm[(at * 2 + 1).toInt()] / 32768f * g
            }
            if (music != null) {
                val local = f - music.startFrame
                if (local >= 0 && local < music.frames) {
                    val g = music.gainAt(msAt(f), clipSound)
                    l += music.pcm[(local * 2).toInt()] / 32768f * g
                    r += music.pcm[(local * 2 + 1).toInt()] / 32768f * g
                }
            }
            out[i * 2] = toShort(limit(l))
            out[i * 2 + 1] = toShort(limit(r))
        }
    }

    /** Leaves quiet sound alone and bends loud peaks under full scale instead of cutting them off. */
    fun limit(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        return sign(x) * (KNEE + (CEILING - KNEE) * tanh((a - KNEE) / (CEILING - KNEE)))
    }

    private fun toShort(x: Float): Short = (x * 32767f).toInt().coerceIn(-32768, 32767).toShort()
}
