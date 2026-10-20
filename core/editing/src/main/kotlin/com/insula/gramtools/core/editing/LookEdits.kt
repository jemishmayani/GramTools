package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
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

    /** The built-in looks. Glow and Outline use the design's accent and text colors when it has them. */
    fun builtIns(project: Project? = null): List<Look> {
        val glow = project?.palette?.get(ColorRole.ACCENT) ?: project?.palette?.get(ColorRole.PRIMARY) ?: Glow
        val ink = project?.palette?.get(ColorRole.TEXT) ?: Ink
        return listOf(
            Look(NONE, "None"),
            Look("soft-card", "Soft card", corner = 0.06f, shadow = Shadow(Color(0x2A000000), blur = 0.08f, offset = Vec2(0f, 0.03f))),
            Look(
                "polaroid", "Polaroid", corner = 0.008f,
                border = Border(0.05f, Color.White, BorderPosition.INSIDE),
                shadow = Shadow(Color(0x38000000), blur = 0.05f, offset = Vec2(0f, 0.02f)),
            ),
            Look("glow", "Glow", corner = 0.06f, shadow = Shadow(Color((0xCC shl 24) or (glow.argb and 0xFFFFFF)), blur = 0.12f, offset = Vec2(0f, 0f))),
            Look("outline", "Outline", corner = 0.04f, border = Border(0.012f, ink, BorderPosition.CENTER)),
            Look("floating", "Floating", corner = 0.05f, shadow = Shadow(Color(0x40000000), blur = 0.14f, offset = Vec2(0f, 0.08f))),
        )
    }

    /** Layers a look applies to: shapes (not arrows) and photos. */
    fun applies(n: Node?) = (n is ShapeNode && n.shape != ShapeType.ARROW) || n is ImageNode

    private fun side(n: Node) = max(1f, min(abs(n.size.width * n.transform.scale.value.x), abs(n.size.height * n.transform.scale.value.y)))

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
                when (n) {
                    is ShapeNode -> n.copy(cornerRadius = if (n.shape == ShapeType.RECT) corner else n.cornerRadius, border = border, shadow = shadow)
                    is ImageNode -> n.copy(cornerRadius = corner, border = border, shadow = shadow)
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
