package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Vec2
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The settings each built-in look offers, in its own words: a Glow's color, size and intensity; a
 * Polaroid's frame; an Outline's thickness; nothing for None. Sizes are fractions of the layer's
 * shorter side, so the same value suits any layer.
 */
object LookKnobs {
    private fun Node.border(): Border? = (this as? ShapeNode)?.border ?: (this as? ImageNode)?.border
    private fun Node.shadow(): Shadow? = (this as? ShapeNode)?.shadow ?: (this as? ImageNode)?.shadow
    private fun Node.corner(): Float = (this as? ShapeNode)?.cornerRadius ?: (this as? ImageNode)?.cornerRadius ?: 0f

    private fun Node.withBorder(b: Border?): Node = when (this) {
        is ShapeNode -> copy(border = b)
        is ImageNode -> copy(border = b)
        else -> this
    }

    private fun Node.withShadow(s: Shadow?): Node = when (this) {
        is ShapeNode -> copy(shadow = s)
        is ImageNode -> copy(shadow = s)
        else -> this
    }

    private fun Node.withCorner(r: Float): Node = when (this) {
        is ShapeNode -> if (shape == ShapeType.RECT) copy(cornerRadius = r.coerceIn(0f, minOf(size.width, size.height) / 2f)) else this
        is ImageNode -> copy(cornerRadius = r.coerceIn(0f, minOf(size.width, size.height) / 2f))
        else -> this
    }

    private val u = LookEdits::unit
    private const val MAX_BLUR = 160f

    private fun Color.withAlpha(a: Float) = Color(((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (argb and 0xFFFFFF))
    private fun alphaOf(c: Color) = (c.argb ushr 24) / 255f

    private fun Fill.firstColor(): Color = when (this) {
        is Fill.Solid -> color
        is Fill.LinearGradient -> stops.first().color
        is Fill.RadialGradient -> stops.first().color
        is Fill.SweepGradient -> stops.first().color
        else -> Color.White
    }

    private fun Border.painted(f: Fill) = if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(color = f.firstColor(), fill = f)
    private fun Shadow.painted(f: Fill) = if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(color = f.firstColor(), fill = f)

    // --- Building blocks ---

    private fun roundness() = Knob.Slider<Node>("roundness", "Roundness", 0f..0.5f, ::percent,
        get = { it.corner() / u(it) }, set = { n, v -> n.withCorner(v * u(n)) })

    private fun borderWidth(label: String, max: Float, position: BorderPosition = BorderPosition.INSIDE, color: Color = Color.White) =
        Knob.Slider<Node>("border-width", label, 0f..max, ::percent,
            get = { (it.border()?.width ?: 0f) / u(it) },
            set = { n, v -> n.withBorder(if (v <= 0f) null else (n.border() ?: Border(0f, color, position)).copy(width = v * u(n))) })

    private fun borderPaint(label: String) = Knob.Paint<Node>("border-paint", label,
        get = { it.border()?.paint ?: Fill.Solid(Color.White) },
        set = { n, f -> n.border()?.let { n.withBorder(it.painted(f)) } ?: n })

    private fun shadowOf(n: Node) = n.shadow() ?: Shadow(Color(0x40000000), blur = 0.08f * u(n), offset = Vec2(0f, 0.03f * u(n)))

    private fun softness(label: String, max: Float) = Knob.Slider<Node>("shadow-blur", label, 0f..max, ::percent,
        get = { (it.shadow()?.blur ?: 0f) / u(it) },
        set = { n, v -> n.withShadow(shadowOf(n).copy(blur = (v * u(n)).coerceAtMost(MAX_BLUR))) })

    private fun intensity(label: String) = Knob.Slider<Node>("shadow-alpha", label, 0f..1f, ::wholePercent,
        get = { n -> n.shadow()?.let { alphaOf(it.color) } ?: 0f },
        set = { n, v ->
            val s = shadowOf(n)
            val fill = (s.fill as? Fill.LinearGradient)?.let { g -> g.copy(stops = g.stops.map { it.copy(color = it.color.withAlpha(v)) }) } ?: s.fill
            n.withShadow(s.copy(color = s.color.withAlpha(v), fill = fill))
        })

    private fun shadowPaint(label: String, gradients: Boolean = false) = Knob.Paint<Node>("shadow-paint", label, gradients = gradients,
        get = { it.shadow()?.paint ?: Fill.Solid(Color.Black) },
        set = { n, f -> n.withShadow(shadowOf(n).painted(f)) })

    private fun distance(label: String, max: Float, showWhen: (Node) -> Boolean = { true }) = Knob.Slider<Node>("shadow-distance", label, 0f..max, ::percent, showWhen = showWhen,
        get = { n -> n.shadow()?.let { hypot(it.offset.x, it.offset.y) / u(n) } ?: 0f },
        set = { n, v ->
            val s = shadowOf(n)
            val a = if (s.offset == Vec2.Zero) Math.toRadians(45.0) else atan2(s.offset.y.toDouble(), s.offset.x.toDouble())
            val d = v * u(n)
            n.withShadow(s.copy(offset = Vec2((cos(a) * d).toFloat(), (sin(a) * d).toFloat())))
        })

    private fun direction(default: Float = 45f, showWhen: (Node) -> Boolean = { true }) = Knob.Angle<Node>("shadow-angle", "Direction", default = default, showWhen = showWhen,
        get = { n -> n.shadow()?.offset?.let(::degrees) ?: default },
        set = { n, deg ->
            val s = shadowOf(n)
            val d = hypot(s.offset.x, s.offset.y).coerceAtLeast(0.02f * u(n))
            val a = Math.toRadians(deg.toDouble())
            n.withShadow(s.copy(offset = Vec2((cos(a) * d).toFloat(), (sin(a) * d).toFloat())))
        })

    /** Lift: how high the layer floats; shadow spread and drop grow together (in its direction, when angled). */
    private fun lift() = Knob.Slider<Node>("lift", "Lift", 0f..0.3f, ::percent,
        get = { (it.shadow()?.blur ?: 0f) / u(it) },
        set = { n, v ->
            val s = shadowOf(n)
            val a = Math.toRadians(if (angled(n)) degrees(s.offset).toDouble() else STRAIGHT_DOWN.toDouble())
            val d = v * 0.55f * u(n)
            n.withShadow(s.copy(blur = (v * u(n)).coerceAtMost(MAX_BLUR), offset = Vec2((cos(a) * d).toFloat(), (sin(a) * d).toFloat())))
        })

    /** A shadow's direction in degrees (0 = right, 90 = down). */
    private fun degrees(o: Vec2): Float = Math.toDegrees(atan2(o.y.toDouble(), o.x.toDouble())).toFloat().let { d -> if (d < 0) d + 360f else d }

    private const val STRAIGHT_DOWN = 90f

    /** True when [n]'s shadow falls at an angle rather than straight down. */
    private fun angled(n: Node): Boolean {
        val o = n.shadow()?.offset ?: return false
        return hypot(o.x, o.y) > 1e-3f && kotlin.math.abs(degrees(o) - STRAIGHT_DOWN) > 0.5f
    }

    /**
     * Straight down (the default: light from above) or at an angle (light from one side). Angled, the
     * shadow's direction and distance can be set.
     */
    private fun shadowFalls() = Knob.Choice<Node>("shadow-falls", "Shadow falls", listOf("Straight down", "At an angle"),
        get = { if (angled(it)) 1 else 0 },
        set = { n, i ->
            val s = shadowOf(n)
            val d = hypot(s.offset.x, s.offset.y).coerceAtLeast(0.03f * u(n))
            val a = Math.toRadians(if (i == 1) ANGLED.toDouble() else STRAIGHT_DOWN.toDouble())
            n.withShadow(s.copy(offset = Vec2((cos(a) * d).toFloat(), (sin(a) * d).toFloat())))
        })

    /** An angled shadow starts down and to the right (light from the top left). */
    private const val ANGLED = 45f

    /** Where shadows fall: the choice, then direction and distance once angled. */
    private fun shadowDirection(): List<Knob<Node>> =
        listOf(shadowFalls(), direction(ANGLED, ::angled), distance("Distance", 0.15f, ::angled))

    private val POSITIONS = listOf(BorderPosition.INSIDE, BorderPosition.CENTER, BorderPosition.OUTSIDE)

    /** Where the frame sits: inside the edge (covering it), centred on it, or outside (the layer stays whole). */
    private fun framePosition(label: String = "Frame sits", default: BorderPosition) = Knob.Choice<Node>(
        "border-position", label, listOf("Inside", "Centre", "Outside"),
        get = { n -> POSITIONS.indexOf(n.border()?.position ?: default) },
        set = { n, i -> n.border()?.let { n.withBorder(it.copy(position = POSITIONS[i])) } ?: n },
    )

    /** Neon: the tube and its glow share one color. */
    private fun neonColor() = Knob.Paint<Node>("neon-color", "Color", gradients = false,
        get = { it.border()?.paint ?: Fill.Solid(Color.White) },
        set = { n, f ->
            val c = f.firstColor()
            val withTube = n.border()?.let { n.withBorder(it.copy(color = c, fill = null)) } ?: n
            withTube.shadow()?.let { s -> withTube.withShadow(s.copy(color = c.withAlpha(alphaOf(s.color)), fill = null)) } ?: withTube
        })

    /**
     * The settings for look [id], or null when it has no special ones (a saved look, or one this
     * version doesn't know): then all settings show. None has no settings at all.
     */
    fun forLook(id: String?): List<Knob<Node>>? = when (id) {
        null, LookEdits.NONE -> emptyList()
        "soft-card" -> listOf(roundness(), softness("Softness", 0.3f), intensity("Darkness")) + shadowDirection()
        "floating", "lifted" -> listOf(lift(), intensity("Darkness"), roundness()) + shadowDirection()
        "bubble", "rounded", "pill" -> listOf(roundness())
        "outline", "thick-outline" -> listOf(
            borderWidth("Thickness", 0.08f, BorderPosition.CENTER, Color.Black), framePosition("Line sits", BorderPosition.CENTER), borderPaint("Line color"), roundness(),
        )
        "hard-shadow" -> listOf(
            distance("Offset", 0.15f), direction(), shadowPaint("Shadow color"),
            borderWidth("Outline", 0.05f, BorderPosition.CENTER, Color.Black), framePosition("Outline sits", BorderPosition.CENTER),
        )
        "offset-block" -> listOf(distance("Offset", 0.15f), direction(), shadowPaint("Block color"), roundness())
        "sticker" -> listOf(borderWidth("Edge", 0.1f, BorderPosition.OUTSIDE), framePosition("Edge sits", BorderPosition.OUTSIDE), borderPaint("Edge color"), intensity("Shadow")) +
            shadowDirection()
        "glow" -> listOf(softness("Glow size", 0.3f), intensity("Intensity"), shadowPaint("Glow color"))
        "neon" -> listOf(borderWidth("Tube", 0.05f, BorderPosition.CENTER), framePosition("Tube sits", BorderPosition.CENTER), softness("Glow size", 0.3f), neonColor())
        "aura" -> listOf(softness("Glow size", 0.3f), intensity("Intensity"), shadowPaint("Colors", gradients = true))
        "dreamy" -> listOf(softness("Glow size", 0.3f), shadowPaint("Color")) + shadowDirection().let { (falls, angle, _) -> listOf(falls, angle, distance("Drop", 0.15f)) }
        // Frames wrap the photo by default (outside, so none of it is covered); each can move in.
        "polaroid" -> listOf(borderWidth("Frame", 0.12f, BorderPosition.OUTSIDE), framePosition(default = BorderPosition.OUTSIDE), borderPaint("Frame color"), intensity("Shadow")) +
            shadowDirection()
        "gallery" -> listOf(borderWidth("Mat", 0.15f, BorderPosition.OUTSIDE), framePosition("Mat sits", BorderPosition.OUTSIDE), borderPaint("Mat color"), intensity("Shadow")) +
            shadowDirection()
        "dark-frame" -> listOf(borderWidth("Frame", 0.12f, BorderPosition.OUTSIDE), framePosition(default = BorderPosition.OUTSIDE), borderPaint("Frame color"), roundness())
        "gradient-ring" -> listOf(borderWidth("Ring", 0.06f, BorderPosition.OUTSIDE), framePosition("Ring sits", BorderPosition.OUTSIDE), borderPaint("Colors"), roundness())
        "hairline" -> listOf(borderWidth("Thickness", 0.08f, BorderPosition.OUTSIDE, Color.Black), framePosition("Line sits", BorderPosition.OUTSIDE), borderPaint("Line color"), roundness())
        else -> null
    }
}
