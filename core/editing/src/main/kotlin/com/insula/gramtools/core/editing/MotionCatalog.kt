package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.Motions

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
    )

    fun preset(id: String?): MotionPreset? = (moves + loops).firstOrNull { it.id == id }

    /** The presets one tab shows: Out leaves out the ones that only make sense arriving; text-only ones need text. */
    fun presetsFor(slot: MotionSlot, text: Boolean): List<MotionPreset> = when (slot) {
        MotionSlot.LOOP -> loops
        MotionSlot.IN -> moves.filter { text || !it.textOnly }
        MotionSlot.OUT -> moves.filter { it.outName != null && (text || !it.textOnly) }
    }

    init {
        // Every preset here is one the engine knows.
        check(moves.all { it.id in Motions.Moves }) { "unknown move" }
        check(loops.all { it.id in Motions.Loops }) { "unknown loop" }
    }
}
