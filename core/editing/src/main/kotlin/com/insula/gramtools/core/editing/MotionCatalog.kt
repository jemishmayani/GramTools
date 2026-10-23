package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.Motions
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LineStyle
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextNode

/** Which part of a layer's animation: arriving, leaving, or repeating while it's shown. */
enum class MotionSlot { IN, OUT, LOOP }

/** The settings a preset offers; each preset shows only the ones that change it. */
enum class MotionSetting { SPEED, DELAY, DIRECTION, STRENGTH, BY, OVERLAP, EASING }

/**
 * A preset as the Animate tool shows it: its name in the In, Out and Loop tabs, the settings
 * that matter for it, the directions it can take, and its default timing.
 */
class MotionPreset(
    val id: String,
    val inName: String,
    val outName: String?,
    val textOnly: Boolean,
    val settings: Set<MotionSetting>,
    val directions: List<MotionDirection> = emptyList(),
    val defaults: Motion,
)

object MotionCatalog {
    private val ALL4 = listOf(MotionDirection.UP, MotionDirection.DOWN, MotionDirection.LEFT, MotionDirection.RIGHT)
    private val TURN = listOf(MotionDirection.LEFT, MotionDirection.RIGHT)
    private val BASE = setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING, MotionSetting.BY)
    private val TEXT = setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING, MotionSetting.OVERLAP)

    private fun m(id: String, ms: Long, easing: Easing = Easing.SMOOTH, stagger: Float = 0.5f, dir: MotionDirection? = null) =
        Motion(id, durationMs = ms, easing = easing, stagger = stagger, direction = dir)

    /** In and Out presets, in the order the tool shows them. */
    val moves: List<MotionPreset> = listOf(
        MotionPreset("fade", "Fade", "Fade", false, BASE, defaults = m("fade", 500)),
        MotionPreset("rise", "Rise", "Sink", false, BASE + MotionSetting.DIRECTION + MotionSetting.STRENGTH, ALL4, m("rise", 650, dir = MotionDirection.UP)),
        MotionPreset("drop", "Drop", "Lift off", false, BASE + MotionSetting.DIRECTION + MotionSetting.STRENGTH, ALL4, m("drop", 650, dir = MotionDirection.DOWN)),
        MotionPreset("slide", "Slide", "Slide away", false, BASE + MotionSetting.DIRECTION + MotionSetting.STRENGTH, ALL4, m("slide", 650, dir = MotionDirection.LEFT)),
        MotionPreset("pop", "Pop", "Shrink", false, BASE + MotionSetting.STRENGTH, defaults = m("pop", 500, Easing.BACK_OUT)),
        MotionPreset("zoom-in", "Zoom in", "Zoom away", false, BASE + MotionSetting.STRENGTH, defaults = m("zoom-in", 700)),
        MotionPreset("zoom-out", "Zoom out", "Grow away", false, BASE + MotionSetting.STRENGTH, defaults = m("zoom-out", 800)),
        MotionPreset("spin", "Spin", "Spin out", false, BASE + MotionSetting.DIRECTION + MotionSetting.STRENGTH, TURN, m("spin", 700, Easing.BACK_OUT, dir = MotionDirection.RIGHT)),
        MotionPreset("wipe", "Wipe", "Wipe off", false, BASE + MotionSetting.DIRECTION, ALL4, m("wipe", 700, dir = MotionDirection.RIGHT)),
        MotionPreset("blur", "Blur in", "Blur out", false, BASE + MotionSetting.STRENGTH, defaults = m("blur", 700)),
        MotionPreset("bounce", "Bounce", null, false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.STRENGTH, MotionSetting.BY), defaults = m("bounce", 900, Easing.LINEAR)),
        MotionPreset("stamp", "Stamp", null, false, BASE + MotionSetting.STRENGTH, defaults = m("stamp", 350)),
        MotionPreset("flicker", "Flicker", "Flicker off", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.BY), defaults = m("flicker", 900, Easing.LINEAR)),
        MotionPreset("grow", "Grow from line", "Collapse", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING), defaults = m("grow", 600)),
        MotionPreset("draw", "Draw on", "Undraw", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING), defaults = m("draw", 900)),
        MotionPreset("trace", "Trace", "Untrace", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING), defaults = m("trace", 1100)),
        MotionPreset("unroll", "Unroll", "Roll up", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING, MotionSetting.DIRECTION), ALL4, m("unroll", 700, dir = MotionDirection.RIGHT)),
        MotionPreset("iris", "Iris", "Iris close", false, setOf(MotionSetting.SPEED, MotionSetting.DELAY, MotionSetting.EASING), defaults = m("iris", 800)),
        MotionPreset("typewriter", "Typewriter", "Erase", true, setOf(MotionSetting.SPEED, MotionSetting.DELAY), defaults = m("typewriter", 1200, Easing.LINEAR, stagger = 0f)),
        MotionPreset("rise-words", "Rise by word", "Sink by word", true, TEXT + MotionSetting.STRENGTH, defaults = m("rise-words", 900, stagger = 0.6f)),
        MotionPreset("fade-lines", "Fade by line", "Fade by line", true, TEXT, defaults = m("fade-lines", 900, stagger = 0.5f)),
        MotionPreset("pop-letters", "Pop by letter", null, true, TEXT + MotionSetting.STRENGTH, defaults = m("pop-letters", 800, Easing.BACK_OUT, stagger = 0.75f)),
        MotionPreset("wave", "Wave", null, true, TEXT + MotionSetting.STRENGTH, defaults = m("wave", 1000, Easing.SPRING, stagger = 0.8f)),
        MotionPreset("sweep", "Sweep by line", "Sweep off", true, TEXT + MotionSetting.DIRECTION, ALL4, m("sweep", 1000, stagger = 0.4f, dir = MotionDirection.RIGHT)),
    )

    /** Loops: name, settings, default cycle. */
    val loops: List<MotionPreset> = listOf(
        MotionPreset("pulse", "Pulse", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("pulse", 1200)),
        MotionPreset("float", "Float", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("float", 2400)),
        MotionPreset("wiggle", "Wiggle", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("wiggle", 900)),
        MotionPreset("sway", "Sway", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("sway", 2400)),
        MotionPreset("spin-loop", "Spin", null, false, setOf(MotionSetting.SPEED, MotionSetting.DIRECTION), TURN, Motion("spin-loop", 6000, easing = Easing.LINEAR)),
        MotionPreset("heartbeat", "Heartbeat", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("heartbeat", 1300)),
        MotionPreset("blink", "Blink", null, false, setOf(MotionSetting.SPEED), defaults = Motion("blink", 2000)),
        MotionPreset("shimmer", "Shimmer", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("shimmer", 1800)),
        MotionPreset("breathe", "Breathe", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("breathe", 3000)),
        MotionPreset("point", "Point", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("point", 1400)),
        MotionPreset("flow", "Flow", null, false, setOf(MotionSetting.SPEED, MotionSetting.DIRECTION), TURN, Motion("flow", 900, easing = Easing.LINEAR, direction = MotionDirection.RIGHT)),
        MotionPreset("orbit", "Orbit", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("orbit", 3000)),
        MotionPreset("ken-burns", "Slow zoom", null, false, setOf(MotionSetting.SPEED, MotionSetting.STRENGTH), defaults = Motion("ken-burns", 8000)),
    )

    fun preset(id: String?): MotionPreset? = (moves + loops).firstOrNull { it.id == id }

    /** The presets one tab shows: Out leaves out the ones that only make sense arriving; text-only ones need text. */
    fun presetsFor(slot: MotionSlot, text: Boolean): List<MotionPreset> =
        presetsFor(slot, if (text) ObjectKind.TEXT else ObjectKind.SHAPE)

    // --- Per object: each kind of layer gets the motions that suit it, best first ---

    /** What a layer is, for choosing its motions. */
    enum class ObjectKind { TEXT, ARROW, DASHED_ARROW, LINE, SHAPE, PHOTO, COLLAGE, GROUP }

    fun kindOf(n: Node): ObjectKind = when {
        n is TextNode -> ObjectKind.TEXT
        n is ShapeNode && n.shape == ShapeType.ARROW ->
            if ((n.arrow?.line ?: LineStyle.SOLID) == LineStyle.SOLID) ObjectKind.ARROW else ObjectKind.DASHED_ARROW
        n is ShapeNode && n.size.width > 0f && n.size.height > 0f &&
            (n.size.width / n.size.height >= 6f || n.size.height / n.size.width >= 6f) -> ObjectKind.LINE
        n is ShapeNode -> ObjectKind.SHAPE
        n is ImageNode -> ObjectKind.PHOTO
        n is CollageNode -> ObjectKind.COLLAGE
        else -> ObjectKind.GROUP
    }

    /** The kind several layers share, or GROUP (general motions) when they differ. */
    fun kindOf(nodes: List<Node>): ObjectKind = nodes.map(::kindOf).distinct().singleOrNull() ?: ObjectKind.GROUP

    private val IN_ORDER = mapOf(
        ObjectKind.TEXT to listOf("rise-words", "typewriter", "fade-lines", "pop-letters", "wave", "sweep", "fade", "rise", "drop", "slide", "pop", "zoom-in", "blur", "wipe", "stamp", "bounce", "flicker", "spin"),
        ObjectKind.ARROW to listOf("draw", "unroll", "fade", "slide", "pop", "wipe", "zoom-in", "bounce", "blur", "flicker"),
        ObjectKind.DASHED_ARROW to listOf("draw", "unroll", "fade", "slide", "pop", "wipe", "zoom-in", "bounce", "blur", "flicker"),
        ObjectKind.LINE to listOf("unroll", "wipe", "fade", "slide", "rise", "flicker", "blur"),
        ObjectKind.SHAPE to listOf("pop", "trace", "iris", "unroll", "fade", "rise", "drop", "slide", "zoom-in", "zoom-out", "spin", "stamp", "bounce", "wipe", "blur", "flicker", "grow"),
        ObjectKind.PHOTO to listOf("zoom-out", "iris", "wipe", "fade", "rise", "slide", "pop", "unroll", "blur", "zoom-in", "drop", "flicker"),
        ObjectKind.COLLAGE to listOf("zoom-out", "wipe", "iris", "fade", "rise", "slide", "pop", "blur", "unroll"),
        ObjectKind.GROUP to listOf("fade", "rise", "drop", "slide", "pop", "zoom-in", "zoom-out", "wipe", "blur", "bounce", "stamp", "spin", "flicker"),
    )

    private val LOOP_ORDER = mapOf(
        ObjectKind.TEXT to listOf("pulse", "float", "heartbeat", "wiggle", "sway", "shimmer", "blink", "breathe"),
        ObjectKind.ARROW to listOf("point", "pulse", "float", "wiggle", "blink"),
        ObjectKind.DASHED_ARROW to listOf("flow", "point", "pulse", "float", "blink"),
        ObjectKind.LINE to listOf("shimmer", "pulse", "blink", "breathe"),
        ObjectKind.SHAPE to listOf("pulse", "float", "orbit", "spin-loop", "wiggle", "sway", "heartbeat", "breathe", "shimmer", "blink"),
        ObjectKind.PHOTO to listOf("ken-burns", "float", "sway", "breathe", "pulse", "shimmer"),
        ObjectKind.COLLAGE to listOf("ken-burns", "float", "breathe", "sway"),
        ObjectKind.GROUP to listOf("float", "pulse", "sway", "wiggle", "spin-loop", "orbit", "breathe", "shimmer", "blink"),
    )

    /** The presets for this kind of layer in one tab, best first. */
    fun presetsFor(slot: MotionSlot, kind: ObjectKind): List<MotionPreset> = when (slot) {
        MotionSlot.LOOP -> LOOP_ORDER.getValue(kind).mapNotNull { id -> loops.firstOrNull { it.id == id } }
        MotionSlot.IN -> IN_ORDER.getValue(kind).mapNotNull { id -> moves.firstOrNull { it.id == id } }
        MotionSlot.OUT -> IN_ORDER.getValue(kind).mapNotNull { id -> moves.firstOrNull { it.id == id && it.outName != null } }
    }

    /** The directions that make sense for [preset] on this layer: a horizontal line unrolls sideways, a vertical one up or down. */
    fun directionsFor(preset: MotionPreset, n: Node?): List<MotionDirection> {
        if (preset.id != "unroll" || n == null) return preset.directions
        return if (n.size.width >= n.size.height) TURN else listOf(MotionDirection.UP, MotionDirection.DOWN)
    }

    /**
     * [preset]'s motion tuned to layer [n] in design [p]: slides come in from the nearest edge,
     * lines unroll along themselves from the end nearest the edge, wipes follow the text's
     * alignment, small things pop more and big ones less, and bigger layers (and longer arrows)
     * take a little longer.
     */
    fun smart(preset: MotionPreset, n: Node, p: Project): Motion {
        val d = preset.defaults
        val b = p.artboardBounds(n.id) ?: return d
        val slideW = p.slideSize.width.toFloat()
        val slideH = p.slideSize.height.toFloat()
        val slideLeft = kotlin.math.floor(((b.left + b.right) / 2f) / slideW) * slideW
        val cx = (((b.left + b.right) / 2f) - slideLeft) / slideW
        val cy = ((b.top + b.bottom) / 2f) / slideH
        val size = kotlin.math.sqrt((b.width * b.height) / (slideW * slideH)).coerceIn(0f, 1f)
        val duration = when (preset.id) {
            "draw" -> 450L + (700f * (b.width.coerceAtLeast(b.height) / slideW).coerceAtMost(1.2f)).toLong()
            else -> (d.durationMs * (0.85f + 0.35f * size)).toLong()
        }
        val direction = when (preset.id) {
            "slide" -> if (cx < 0.5f) MotionDirection.RIGHT else MotionDirection.LEFT
            "rise" -> MotionDirection.UP
            "drop" -> MotionDirection.DOWN
            "unroll" -> if (n.size.width >= n.size.height) {
                if (cx > 0.66f) MotionDirection.LEFT else MotionDirection.RIGHT
            } else {
                if (cy > 0.66f) MotionDirection.UP else MotionDirection.DOWN
            }
            "wipe", "sweep" -> when {
                n is TextNode && n.style.align == TextAlign.END -> MotionDirection.LEFT
                n !is TextNode && b.height > b.width * 2f -> MotionDirection.DOWN
                else -> MotionDirection.RIGHT
            }
            "spin" -> if (cx < 0.5f) MotionDirection.LEFT else MotionDirection.RIGHT
            else -> d.direction
        }
        val strength = when (preset.id) {
            "pop", "stamp" -> (1.2f - 0.8f * size).coerceIn(0.4f, 1.3f)
            "zoom-in", "zoom-out" -> (1.1f - 0.6f * size).coerceIn(0.4f, 1.1f)
            "ken-burns" -> 1f
            else -> d.strength
        }
        return d.copy(durationMs = if (preset in loops) d.durationMs else duration.coerceAtLeast(150L), direction = direction, strength = strength)
    }

    init {
        // Every preset here is one the engine knows.
        check(moves.all { it.id in Motions.Moves }) { "unknown move" }
        check(loops.all { it.id in Motions.Loops }) { "unknown loop" }
    }
}
