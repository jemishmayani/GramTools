package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Look
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Ready-made looks, applying them to shapes and photo frames, and capturing a layer's look to save. */
object LookEdits {
    const val NONE = "none"
    private const val MAX_BLUR = 160f

    private val Ink = Color.fromHex("#FF141418")
    private val Glow = Color.fromHex("#FF7C5CFF")

    /** A named set of built-in looks (Soft, Bold, Glow, Frames). */
    data class LookGroup(val name: String, val looks: List<Look>)

    private fun Color.alpha(a: Int) = Color((a shl 24) or (argb and 0xFFFFFF))

    private fun soft(blur: Float, dy: Float, alpha: Int, color: Color = Color.Black) = Shadow(color.alpha(alpha), blur = blur, offset = Vec2(0f, dy))

    /**
     * The built-in looks, grouped. Colored ones use the design's own palette (accent, primary, text)
     * when it has one, so they match the design.
     */
    fun builtInGroups(project: Project? = null, theme: List<Color> = emptyList()): List<LookGroup> {
        // Colored looks use the design's palette, else the most vivid colors on its slide.
        val vivid = theme.filter { ColorTheory.hsl(it)[1] > 0.3f && ColorTheory.hsl(it)[2] in 0.2f..0.8f }
        val accent = project?.palette?.get(ColorRole.ACCENT) ?: project?.palette?.get(ColorRole.PRIMARY) ?: vivid.firstOrNull() ?: Glow
        val primary = project?.palette?.get(ColorRole.PRIMARY) ?: vivid.getOrNull(1) ?: accent
        val ink = project?.palette?.get(ColorRole.TEXT) ?: theme.filter { ColorTheory.isDark(it) }.minByOrNull { ColorTheory.luminance(it) } ?: Ink
        val gradient = Fill.LinearGradient(listOf(GradientStop(0f, primary), GradientStop(1f, accent)), angleDegrees = 135f)
        return listOf(
            LookGroup("Soft", listOf(
                Look("soft-card", "Soft card", corner = 0.06f, shadow = soft(0.08f, 0.03f, 0x2A)),
                Look("floating", "Floating", corner = 0.05f, shadow = soft(0.14f, 0.08f, 0x40)),
                Look("lifted", "Lifted", corner = 0.04f, shadow = soft(0.2f, 0.12f, 0x30)),
                Look("bubble", "Bubble", corner = 0.25f, shadow = soft(0.06f, 0.02f, 0x22)),
                Look("rounded", "Rounded", corner = 0.1f),
                Look("pill", "Pill", corner = 0.5f),
            )),
            LookGroup("Bold", listOf(
                Look("outline", "Outline", corner = 0.04f, border = Border(0.012f, ink, BorderPosition.CENTER)),
                Look("thick-outline", "Thick outline", corner = 0.04f, border = Border(0.035f, ink, BorderPosition.CENTER)),
                Look("hard-shadow", "Hard shadow", corner = 0.02f, border = Border(0.012f, ink, BorderPosition.CENTER),
                    shadow = Shadow(ink, blur = 0f, offset = Vec2(0.04f, 0.04f))),
                Look("offset-block", "Offset block", corner = 0.04f, shadow = Shadow(accent.alpha(0xFF), blur = 0f, offset = Vec2(0.05f, 0.05f))),
                Look("sticker", "Sticker", corner = 0.08f, border = Border(0.04f, Color.White, BorderPosition.OUTSIDE), shadow = soft(0.03f, 0.015f, 0x40)),
            )),
            LookGroup("Glow", listOf(
                Look("glow", "Glow", corner = 0.06f, shadow = Shadow(accent.alpha(0xCC), blur = 0.12f, offset = Vec2(0f, 0f))),
                Look("neon", "Neon", corner = 0.06f, border = Border(0.012f, accent.alpha(0xFF), BorderPosition.CENTER),
                    shadow = Shadow(accent.alpha(0xDD), blur = 0.1f, offset = Vec2(0f, 0f))),
                Look("aura", "Aura", corner = 0.08f,
                    shadow = Shadow(primary.alpha(0xCC), blur = 0.14f, offset = Vec2(0f, 0f),
                        fill = Fill.LinearGradient(listOf(GradientStop(0f, primary.alpha(0xCC)), GradientStop(1f, accent.alpha(0xCC))), angleDegrees = 135f))),
                Look("dreamy", "Dreamy", corner = 0.1f, shadow = Shadow(primary.alpha(0x80), blur = 0.12f, offset = Vec2(0f, 0.06f))),
            )),
            LookGroup("Frames", listOf(
                Look("polaroid", "Polaroid", corner = 0.008f, border = Border(0.05f, Color.White, BorderPosition.OUTSIDE), shadow = soft(0.05f, 0.02f, 0x38)),
                Look("gallery", "Gallery mat", border = Border(0.08f, Color.White, BorderPosition.OUTSIDE), shadow = soft(0.04f, 0.015f, 0x26)),
                Look("dark-frame", "Dark frame", corner = 0.01f, border = Border(0.05f, ink, BorderPosition.OUTSIDE)),
                Look("gradient-ring", "Gradient ring", corner = 0.06f, border = Border(0.025f, primary, BorderPosition.OUTSIDE, fill = gradient)),
                Look("hairline", "Hairline", border = Border(0.004f, ink, BorderPosition.OUTSIDE)),
            )),
        )
    }

    /** Every built-in look: None first, then each group's. */
    fun builtIns(project: Project? = null): List<Look> = listOf(Look(NONE, "None")) + builtInGroups(project).flatMap { it.looks }

    /** True when layer [id] currently wears [look] (the same corners, border and shadow, give or take rounding). */
    fun matches(p: Project, id: String, look: Look): Boolean {
        val now = capture(p, id, "", "") ?: return false
        fun near(a: Float, b: Float) = abs(a - b) < 0.004f
        val b1 = now.border
        val b2 = look.border
        val s1 = now.shadow
        val s2 = look.shadow
        val bordersMatch = (b1 == null && b2 == null) || (b1 != null && b2 != null && near(b1.width, b2.width) && b1.position == b2.position && b1.color == b2.color)
        val shadowsMatch = (s1 == null && s2 == null) ||
            (s1 != null && s2 != null && near(s1.blur, s2.blur) && near(s1.offset.x, s2.offset.x) && near(s1.offset.y, s2.offset.y) && s1.color == s2.color)
        val n = p.findNode(id)
        val cornerCounts = !(n is ShapeNode && n.shape != ShapeType.RECT) && !(n is ImageNode && n.mask != com.insula.gramtools.core.model.MaskShape.RECT)
        return (!cornerCounts || near(now.corner, look.corner.coerceAtMost(0.5f))) && bordersMatch && shadowsMatch
    }

    /** Layers a look applies to: shapes (not arrows) and photos. */
    fun applies(n: Node?) = (n is ShapeNode && n.shape != ShapeType.ARROW) || n is ImageNode

    private fun side(n: Node) = max(1f, min(abs(n.size.width * n.transform.scale.value.x), abs(n.size.height * n.transform.scale.value.y)))

    /** One "look unit" of layer [n] in its own pixels: its shorter side (sizes in looks are fractions of it). */
    fun unit(n: Node): Float = side(n) / max(1e-3f, abs(n.transform.scale.value.x))

    fun apply(ids: Collection<String>, look: Look) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n ->
                if (!applies(n)) return@updateNode n
                val s = side(n)
                // Scale is applied when drawing, so sizes are set in the layer's own units.
                val unit = s / max(1e-3f, abs(n.transform.scale.value.x))
                val corner = (look.corner * unit).coerceAtMost(min(n.size.width, n.size.height) / 2f)
                val border = look.border?.let { b -> b.copy(width = b.width * unit) }
                val shadow = look.shadow?.let { sh ->
                    sh.copy(blur = (sh.blur * unit).coerceAtMost(MAX_BLUR), offset = Vec2(sh.offset.x * unit, sh.offset.y * unit))
                }
                val id = look.id.takeIf { it != NONE }
                when (n) {
                    is ShapeNode -> n.copy(cornerRadius = if (n.shape == ShapeType.RECT) corner else n.cornerRadius, border = border, shadow = shadow, look = id)
                    is ImageNode -> n.copy(cornerRadius = corner, border = border, shadow = shadow, look = id)
                    else -> n
                }
            }
        }
    }

    /** The look of layer [id] (relative to its size), to save under [name]; null if it can't have one. */
    fun capture(p: Project, id: String, name: String, newId: String): Look? {
        val n = p.findNode(id)?.takeIf { applies(it) } ?: return null
        val unit = side(n) / max(1e-3f, abs(n.transform.scale.value.x))
        val corner: Float
        val border: Border?
        val shadow: Shadow?
        when (n) {
            is ShapeNode -> { corner = if (n.shape == ShapeType.RECT) n.cornerRadius else 0f; border = n.border; shadow = n.shadow }
            is ImageNode -> { corner = n.cornerRadius; border = n.border; shadow = n.shadow }
            else -> return null
        }
        return Look(
            id = newId, name = name.trim().ifBlank { "My look" }, corner = corner / unit,
            border = border?.let { b -> b.copy(width = b.width / unit, color = (b.fill as? Fill.Solid)?.color ?: b.color, fill = b.fill?.takeIf { it !is Fill.Solid }) },
            shadow = shadow?.let { s -> s.copy(blur = s.blur / unit, offset = Vec2(s.offset.x / unit, s.offset.y / unit)) },
        )
    }
}
