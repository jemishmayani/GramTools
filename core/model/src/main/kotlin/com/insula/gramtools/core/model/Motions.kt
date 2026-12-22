package com.insula.gramtools.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * What animation does to a layer at one moment, on top of its own pose (position, size, rotation,
 * opacity, keyframes included). Distances and blur are in artboard pixels.
 */
data class MotionState(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val blur: Float = 0f,
    /** A wipe: how much of the layer shows (0..1) and which way the edge travels. */
    val reveal: Reveal? = null,
    /** Text animated letter by letter, word by word or line by line: the pieces' own states. */
    val pieces: TextPieces? = null,
    /** Lines and outlines drawn on: how much of an arrow's line, or a shape's outline, is drawn (0..1). */
    val trim: Float? = null,
    /** A circle opening from the middle: how far (0..1 of the way to the corners). */
    val iris: Float? = null,
    /** Scaling grows from this edge instead of the layer's middle (unrolling). */
    val edge: MotionDirection? = null,
    /** A nudge along the layer's own direction (an arrow pointing), in artboard pixels. */
    val nudge: Float = 0f,
    /** Dashes and dots marching along a dashed arrow, as a fraction of one dash and gap. */
    val dashPhase: Float = 0f,
) {
    val isRest: Boolean get() = this == Rest

    /** [other] applied on top of this one. */
    operator fun plus(other: MotionState): MotionState = MotionState(
        dx = dx + other.dx, dy = dy + other.dy,
        scaleX = scaleX * other.scaleX, scaleY = scaleY * other.scaleY,
        rotation = rotation + other.rotation,
        opacity = opacity * other.opacity,
        blur = blur + other.blur,
        reveal = other.reveal ?: reveal,
        pieces = other.pieces ?: pieces,
        trim = other.trim ?: trim,
        iris = other.iris ?: iris,
        edge = other.edge ?: edge,
        nudge = nudge + other.nudge,
        dashPhase = dashPhase + other.dashPhase,
    )

    companion object {
        val Rest = MotionState()
    }
}

data class Reveal(val fraction: Float, val direction: MotionDirection)

/**
 * Text pieces: piece k of n (letters, words or lines, as [split] says) gets its own state from
 * [stateOf]. The renderer splits the text and asks for each piece.
 */
class TextPieces(val split: TextSplit, private val motion: Motion, private val progress: Float, private val entering: Boolean, private val unit: Float) {
    fun stateOf(k: Int, n: Int): MotionState {
        val p = Motions.pieceProgress(progress, k, n, motion.stagger)
        val eased = motion.easing.transform(p)
        return Motions.preset(motion, if (entering) eased else 1f - eased, unit, raw = if (entering) p else 1f - p)
    }

    override fun equals(other: Any?) = other is TextPieces && other.split == split && other.motion == motion &&
        other.progress == progress && other.entering == entering && other.unit == unit

    override fun hashCode() = (split.hashCode() * 31 + motion.hashCode()) * 31 + progress.hashCode()
}

/** The presets and their timing. Pure functions of the layer's animation and the time. */
object Motions {
    /** Presets that only make sense on text: they always split it. */
    val TextOnly: Map<String, TextSplit> = mapOf(
        "typewriter" to TextSplit.LETTER, "rise-words" to TextSplit.WORD, "fade-lines" to TextSplit.LINE,
        "pop-letters" to TextSplit.LETTER, "wave" to TextSplit.LETTER, "sweep" to TextSplit.LINE,
    )

    /** The base move of each text-only preset (how each piece arrives). */
    private val TextBase = mapOf(
        "typewriter" to "appear", "rise-words" to "rise", "fade-lines" to "fade",
        "pop-letters" to "pop", "wave" to "rise", "sweep" to "wipe",
    )

    /** Every in/out preset id. Out uses the same ids played backwards (the layer leaves the way it came). */
    val Moves = listOf(
        "fade", "rise", "drop", "slide", "pop", "zoom-in", "zoom-out", "spin", "wipe", "blur",
        "bounce", "stamp", "flicker", "grow", "draw", "trace", "unroll", "iris",
    ) + TextOnly.keys

    val Loops = listOf("pulse", "float", "wiggle", "sway", "spin-loop", "heartbeat", "blink", "shimmer", "breathe", "point", "flow", "orbit", "ken-burns")

    /**
     * The layer's animation state at [timeMs] in a design [designMs] long, or null when the layer
     * isn't on screen then. [unit] scales distances: artboard pixels per pixel of a 1080-wide slide.
     */
    fun stateAt(a: LayerAnimation?, timeMs: Long, designMs: Long, unit: Float = 1f): MotionState? {
        if (a == null || designMs <= 0L) return MotionState.Rest
        val start = a.startMs.coerceAtMost(designMs)
        val end = (a.endMs ?: designMs).coerceIn(start, designMs)
        if (timeMs < start || timeMs > end || (timeMs == end && end < designMs)) return null
        var state = MotionState.Rest
        a.enter?.let { m ->
            val local = timeMs - start - m.delayMs
            val p = (local.toFloat() / m.durationMs).coerceIn(0f, 1f)
            if (local < 0L && m.by == null && m.preset !in TextOnly) state += away(m)
            else if (p < 1f) state += move(m, p, entering = true, unit)
        }
        a.exit?.let { m ->
            val local = timeMs - (end - m.delayMs - m.durationMs)
            val q = (local.toFloat() / m.durationMs).coerceIn(0f, 1f)
            if (timeMs > end - m.delayMs) state += away(m)
            else if (q > 0f) state += move(m, q, entering = false, unit)
        }
        a.loop?.let { m ->
            val phase = ((timeMs - start + a.loopOffsetMs).toFloat() / m.durationMs).let { it - floor(it) }
            state += loop(m, phase, unit)
        }
        return state
    }

    /** The state fully away (before an entrance starts, after an exit ends): hidden. */
    private fun away(m: Motion) = MotionState(opacity = 0f)

    /** [p] = 0..1 through the motion: entering goes from away to rest, leaving from rest to away. */
    private fun move(m: Motion, p: Float, entering: Boolean, unit: Float): MotionState {
        val split = m.by ?: TextOnly[m.preset]
        if (split != null) return MotionState(pieces = TextPieces(split, m.copy(preset = TextBase[m.preset] ?: m.preset), p, entering, unit))
        val eased = m.easing.transform(p)
        return preset(m, if (entering) eased else 1f - eased, unit, raw = if (entering) p else 1f - p)
    }

    /**
     * Piece [k] of [n]'s own progress when the whole text is [p] through: pieces start one after
     * another, overlapping by [stagger] (1 = all together, 0 = strictly one after the other).
     */
    fun pieceProgress(p: Float, k: Int, n: Int, stagger: Float): Float {
        if (n <= 1) return p
        val overlap = stagger.coerceIn(0f, 1f)
        val span = 1f / (1f + (n - 1) * (1f - overlap))
        val start = k * span * (1f - overlap)
        return ((p - start) / span).coerceIn(0f, 1f)
    }

    /**
     * A preset at [r] = 0 (away) .. 1 (at rest), after easing; [raw] is the un-eased progress for
     * presets with their own rhythm (flicker, bounce).
     */
    fun preset(m: Motion, r: Float, unit: Float, raw: Float = r): MotionState {
        val s = m.strength.coerceIn(0f, 2f)
        val away = 1f - r
        val fadeIn = (r * 2.5f).coerceIn(0f, 1f)
        fun travel(dist: Float, dir: MotionDirection): MotionState {
            val d = dist * s * unit * away
            return when (dir) {
                MotionDirection.UP -> MotionState(dy = d, opacity = fadeIn)
                MotionDirection.DOWN -> MotionState(dy = -d, opacity = fadeIn)
                MotionDirection.LEFT -> MotionState(dx = d, opacity = fadeIn)
                MotionDirection.RIGHT -> MotionState(dx = -d, opacity = fadeIn)
            }
        }
        return when (m.preset) {
            "appear" -> MotionState(opacity = if (raw > 0f) 1f else 0f)
            "fade" -> MotionState(opacity = r.coerceIn(0f, 1f))
            "rise" -> travel(RISE, m.direction ?: MotionDirection.UP)
            "drop" -> travel(RISE, m.direction ?: MotionDirection.DOWN)
            "slide" -> travel(SLIDE, m.direction ?: MotionDirection.LEFT)
            "pop" -> (lerp(1f - 0.5f * s.coerceAtMost(1.6f), 1f, r)).let { k -> MotionState(scaleX = k, scaleY = k, opacity = (r * 3f).coerceIn(0f, 1f)) }
            "zoom-in" -> lerp(1f - 0.3f * s, 1f, r).coerceAtLeast(0.01f).let { k -> MotionState(scaleX = k, scaleY = k, opacity = r.coerceIn(0f, 1f)) }
            "zoom-out" -> lerp(1f + 0.4f * s, 1f, r).let { k -> MotionState(scaleX = k, scaleY = k, opacity = r.coerceIn(0f, 1f)) }
            "spin" -> {
                val turn = 180f * s * away * if (m.direction == MotionDirection.LEFT) 1f else -1f
                val k = lerp(0.5f, 1f, r).coerceAtLeast(0.01f)
                MotionState(rotation = turn, scaleX = k, scaleY = k, opacity = fadeIn)
            }
            // The whole frame's width (times strength, for another way): one picture pushing the next, for transitions.
            "push" -> (PUSH * s * unit * away).let { d ->
                when (m.direction ?: MotionDirection.LEFT) {
                    MotionDirection.UP -> MotionState(dy = d)
                    MotionDirection.DOWN -> MotionState(dy = -d)
                    MotionDirection.LEFT -> MotionState(dx = d)
                    MotionDirection.RIGHT -> MotionState(dx = -d)
                }
            }
            "wipe" -> MotionState(reveal = Reveal(r.coerceIn(0f, 1f), m.direction ?: MotionDirection.RIGHT))
            "blur" -> MotionState(blur = BLUR * s * unit * away.coerceAtLeast(0f), opacity = r.coerceIn(0f, 1f))
            "bounce" -> {
                // Falls in and bounces to rest, whatever the easing.
                val b = bounceOut(raw)
                MotionState(dy = -RISE * 2f * s * unit * (1f - b), opacity = (raw * 4f).coerceIn(0f, 1f))
            }
            "stamp" -> lerp(1f + 0.8f * s, 1f, r).let { k -> MotionState(scaleX = k, scaleY = k, opacity = (r * 4f).coerceIn(0f, 1f)) }
            "flicker" -> {
                // Stutters on, like a neon sign warming up; steady from three quarters.
                val on = raw >= 0.75f || sin(raw * 47f) + sin(raw * 23f) > 0.2f
                MotionState(opacity = if (on) 1f else 0.08f)
            }
            "grow" -> MotionState(scaleX = r.coerceAtLeast(0.001f))
            // Arrows: the line is drawn from its start, the head riding the tip.
            "draw" -> MotionState(trim = r.coerceIn(0f, 1f))
            // Shapes: the outline is traced around, then the fill comes in.
            "trace" -> MotionState(trim = r.coerceIn(0f, 1f))
            // Lines and bars: grow from one edge the way they travel (Right = from the left edge).
            "unroll" -> {
                val dir = m.direction ?: MotionDirection.RIGHT
                val k = r.coerceAtLeast(0.001f)
                val from = when (dir) {
                    MotionDirection.RIGHT -> MotionDirection.LEFT
                    MotionDirection.LEFT -> MotionDirection.RIGHT
                    MotionDirection.DOWN -> MotionDirection.UP
                    MotionDirection.UP -> MotionDirection.DOWN
                }
                if (dir == MotionDirection.LEFT || dir == MotionDirection.RIGHT) MotionState(scaleX = k, edge = from) else MotionState(scaleY = k, edge = from)
            }
            "iris" -> MotionState(iris = r.coerceIn(0f, 1f))
            else -> MotionState(opacity = r.coerceIn(0f, 1f))
        }
    }

    /** A loop at [phase] 0..1 of its cycle. */
    fun loop(m: Motion, phase: Float, unit: Float): MotionState {
        val s = m.strength.coerceIn(0f, 2f)
        val wave = sin(2f * PI.toFloat() * phase)
        return when (m.preset) {
            "pulse" -> (1f + 0.06f * s * wave).let { MotionState(scaleX = it, scaleY = it) }
            "float" -> MotionState(dy = -14f * s * unit * wave)
            "wiggle" -> MotionState(rotation = 5f * s * sin(4f * PI.toFloat() * phase))
            "sway" -> MotionState(rotation = 7f * s * wave)
            "spin-loop" -> MotionState(rotation = 360f * phase * if (m.direction == MotionDirection.LEFT) -1f else 1f)
            "heartbeat" -> (1f + 0.12f * s * beat(phase)).let { MotionState(scaleX = it, scaleY = it) }
            "blink" -> MotionState(opacity = if (phase < 0.8f) 1f else lerp(1f, 0.15f, abs(1f - (phase - 0.8f) / 0.1f).let { 1f - it }.coerceIn(0f, 1f)))
            "shimmer" -> MotionState(opacity = 1f - 0.25f * s.coerceAtMost(1.6f) * (0.5f - 0.5f * cos(2f * PI.toFloat() * phase)))
            "breathe" -> (1f + 0.035f * s * wave).let { MotionState(scaleX = it, scaleY = it, opacity = 0.92f + 0.08f * wave) }
            // An arrow pointing: a quick push forward along itself, then back.
            "point" -> MotionState(nudge = 18f * s * unit * beat(phase))
            // Dashes marching along a dashed or dotted arrow.
            "flow" -> MotionState(dashPhase = phase * if (m.direction == MotionDirection.LEFT) -1f else 1f)
            "orbit" -> (12f * s * unit).let { r -> MotionState(dx = r * cos(2f * PI.toFloat() * phase), dy = r * sin(2f * PI.toFloat() * phase)) }
            // A photo's slow zoom and drift, back and forth.
            "ken-burns" -> (0.5f - 0.5f * cos(2f * PI.toFloat() * phase)).let { e -> (1f + 0.08f * s * e).let { k -> MotionState(scaleX = k, scaleY = k, dx = 10f * s * unit * e) } }
            else -> MotionState.Rest
        }
    }

    /** Two quick beats then rest, like a heart. */
    private fun beat(phase: Float): Float {
        fun bump(c: Float, w: Float) = (1f - abs(phase - c) / w).coerceAtLeast(0f).let { it * it }
        return bump(0.12f, 0.1f) + 0.7f * bump(0.32f, 0.1f)
    }

    private fun bounceOut(x: Float): Float {
        val n = 7.5625f
        val d = 2.75f
        return when {
            x < 1f / d -> n * x * x
            x < 2f / d -> (x - 1.5f / d).let { n * it * it + 0.75f }
            x < 2.5f / d -> (x - 2.25f / d).let { n * it * it + 0.9375f }
            x < 1f -> (x - 2.625f / d).let { n * it * it + 0.984375f }
            else -> 1f
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Natural travel of Rise/Drop and of Slide, and Blur-in's starting blur, on a 1080-wide slide. */
    private const val RISE = 90f
    private const val SLIDE = 320f
    private const val PUSH = 1080f
    private const val BLUR = 28f
}
