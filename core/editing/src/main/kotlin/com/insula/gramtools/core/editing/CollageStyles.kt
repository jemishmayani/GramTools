package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageFit
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.Vec2

/**
 * A collage style: spacing, margin, corners, background, a frame and shadow on every cell and an
 * optional scatter, set in one tap; [knobs] are the few settings that matter for it.
 */
class CollageStyle(
    val id: String,
    val name: String,
    /** Restyles a collage (sizes are fractions of its shorter side); [firstPhoto] is for photo backdrops. */
    val restyle: (CollageNode, String?) -> CollageNode,
    val knobs: List<Knob<CollageNode>>,
)

/** The built-in collage styles. */
object CollageStyles {
    private fun side(c: CollageNode) = maxOf(1f, minOf(c.size.width, c.size.height))
    private fun hex(h: String) = Color.fromHex("#FF$h")

    // --- Settings (sizes as fractions of the collage's shorter side) ---

    private fun spacing(label: String = "Spacing", max: Float = 0.1f) = Knob.Slider<CollageNode>("gap", label, 0f..max, ::percent,
        get = { it.gap / side(it) },
        set = { c, v -> CollageEdits.relaid(c, c.copy(gap = v * side(c), margin = if (c.margin > 0f) v * side(c) * marginRatio(c) else 0f)) })

    /** Margin follows spacing in the styles that have one, keeping their proportions. */
    private fun marginRatio(c: CollageNode) = if (c.gap > 0f) c.margin / c.gap else 1f

    private fun roundness(max: Float = 0.25f) = Knob.Slider<CollageNode>("corners", "Roundness", 0f..max, ::percent,
        get = { it.cornerRadius / side(it) },
        set = { c, v -> c.copy(cornerRadius = v * side(c)) })

    private fun background(label: String) = Knob.Paint<CollageNode>("background", label,
        get = { it.background ?: Fill.Solid(Color.White) },
        set = { c, f -> c.copy(background = f) })

    private fun frameSize(label: String, max: Float) = Knob.Slider<CollageNode>("frame", label, 0f..max, ::percent,
        get = { (it.cellBorder?.width ?: 0f) / side(it) },
        set = { c, v -> c.copy(cellBorder = if (v <= 0f) null else (c.cellBorder ?: Border(0f, Color.White)).copy(width = v * side(c))) })

    private fun framePaint(label: String) = Knob.Paint<CollageNode>("frame-paint", label,
        get = { it.cellBorder?.paint ?: Fill.Solid(Color.White) },
        set = { c, f ->
            c.cellBorder?.let { b -> c.copy(cellBorder = if (f is Fill.Solid) b.copy(color = f.color, fill = null) else b.copy(fill = f)) } ?: c
        })

    private fun lift() = Knob.Slider<CollageNode>("lift", "Lift", 0f..0.12f, ::percent,
        get = { (it.cellShadow?.blur ?: 0f) / side(it) },
        set = { c, v ->
            c.copy(cellShadow = if (v <= 0f) null else (c.cellShadow ?: Shadow(Color(0x40000000))).copy(blur = v * side(c), offset = Vec2(0f, v * 0.5f * side(c))))
        })

    private fun scatter() = Knob.Slider<CollageNode>("tilt", "Scatter", 0f..15f, { "${it.toInt()}°" },
        get = { it.tilt },
        set = { c, v -> c.copy(tilt = v).withCellFrames() })

    private fun blur() = Knob.Slider<CollageNode>("blur", "Backdrop blur", 0f..120f, { "${it.toInt()}" },
        get = { (it.background as? Fill.ImageFill)?.blurRadius ?: 0f },
        set = { c, v -> (c.background as? Fill.ImageFill)?.let { c.copy(background = it.copy(blurRadius = v)) } ?: c })

    // --- Styles ---

    private fun base(c: CollageNode, gap: Float, margin: Float, corner: Float, background: Fill?, tilt: Float = 0f, border: Border? = null, shadow: Shadow? = null): CollageNode {
        val s = side(c)
        return CollageEdits.relaid(c, c.copy(
            gap = gap * s, margin = margin * s, cornerRadius = corner * s, background = background, tilt = tilt,
            cellBorder = border?.copy(width = border.width * s),
            cellShadow = shadow?.copy(blur = shadow.blur * s, offset = Vec2(shadow.offset.x * s, shadow.offset.y * s)),
        ))
    }

    private fun soft(blur: Float, dy: Float, alpha: Int) = Shadow(Color((alpha shl 24) or 0), blur = blur, offset = Vec2(0f, dy))

    val all: List<CollageStyle> = listOf(
        CollageStyle("classic", "Classic", { c, _ -> base(c, 0.015f, 0f, 0f, Fill.Solid(Color.White)) },
            listOf(spacing(), background("Spacing color"))),
        CollageStyle("seamless", "Seamless", { c, _ -> base(c, 0f, 0f, 0f, null) }, emptyList()),
        CollageStyle("rounded", "Rounded", { c, _ -> base(c, 0.02f, 0.02f, 0.04f, Fill.Solid(Color.White)) },
            listOf(spacing(), roundness(), background("Background"))),
        CollageStyle("floating", "Floating", { c, _ -> base(c, 0.045f, 0.045f, 0.03f, Fill.Solid(hex("F1F1F3")), shadow = soft(0.05f, 0.025f, 0x40)) },
            listOf(spacing(), lift(), roundness(), background("Background"))),
        CollageStyle("gallery", "Gallery wall", { c, _ ->
            base(c, 0.05f, 0.07f, 0f, Fill.Solid(hex("EEE9E2")), border = Border(0.025f, Color.White, BorderPosition.INSIDE), shadow = soft(0.03f, 0.012f, 0x30))
        }, listOf(spacing(), frameSize("Mat", 0.08f), framePaint("Mat color"), background("Wall color"))),
        CollageStyle("polaroid", "Polaroid scatter", { c, _ ->
            base(c, 0.06f, 0.07f, 0f, Fill.Solid(hex("CDB79A")), tilt = 5f, border = Border(0.022f, Color.White, BorderPosition.INSIDE), shadow = soft(0.03f, 0.015f, 0x48))
        }, listOf(scatter(), frameSize("Frame", 0.06f), spacing(), background("Background"))),
        CollageStyle("film", "Film strip", { c, _ -> base(c, 0.02f, 0.04f, 0.008f, Fill.Solid(hex("111111"))) },
            listOf(spacing(), background("Film color"))),
        CollageStyle("outline", "Outline", { c, _ -> base(c, 0.025f, 0.025f, 0f, null, border = Border(0.006f, hex("141418"), BorderPosition.CENTER)) },
            listOf(frameSize("Line thickness", 0.03f), framePaint("Line color"), spacing())),
        CollageStyle("bubbles", "Bubbles", { c, _ -> base(c, 0.03f, 0.03f, 1f, Fill.Solid(Color.White)) },
            listOf(spacing(), background("Background"))),
        CollageStyle("backdrop", "Blurred backdrop", { c, photo ->
            base(c, 0.035f, 0.06f, 0.025f, photo?.let { Fill.ImageFill(it, ImageFit.COVER, 40f) } ?: Fill.Solid(hex("E8E8EC")), shadow = soft(0.04f, 0.02f, 0x50))
        }, listOf(blur(), spacing(), roundness())),
        CollageStyle("magazine", "Magazine", { c, _ -> base(c, 0.006f, 0f, 0f, Fill.Solid(Color.White)) },
            listOf(spacing("Line thickness", 0.03f), background("Line color"))),
    )

    fun byId(id: String?): CollageStyle? = all.firstOrNull { it.id == id }

    /** Styles whose background is a calm light tint (they follow the design's colors). */
    private val LIGHT = setOf("classic", "rounded", "floating", "gallery", "bubbles", "polaroid")

    /**
     * Restyles collage [id] with [style], remembering it so the Style panel shows its settings.
     * With the slide's [theme] colors, the style's background takes a tint of the design's main hue
     * (light for most styles, deep for Film strip) instead of a fixed color.
     */
    fun apply(id: String, style: CollageStyle, theme: List<Color> = emptyList()) = Command { p ->
        p.updateNode(id) { n ->
            val c = n as? CollageNode ?: return@updateNode n
            val photo = c.cells.firstOrNull { it.assetId.isNotEmpty() && p.assets.containsKey(it.assetId) }?.assetId
            val styled = style.restyle(c, photo).copy(style = style.id)
            val vivid = theme.firstOrNull { ColorTheory.hsl(it)[1] > 0.25f && ColorTheory.hsl(it)[2] in 0.15f..0.85f }
            if (vivid == null || styled.background !is Fill.Solid) return@updateNode styled
            val (h, sat, _) = ColorTheory.hsl(vivid)
            val tint = when (style.id) {
                in LIGHT -> ColorTheory.fromHsl(h, (sat * 0.35f).coerceAtMost(0.4f), if (style.id == "polaroid") 0.82f else 0.95f)
                "film" -> ColorTheory.fromHsl(h, (sat * 0.4f).coerceAtMost(0.35f), 0.08f)
                else -> null
            }
            if (tint == null) styled else styled.copy(background = Fill.Solid(tint))
        }
    }

    /** Changes collage [id] with [change] (one of its style's settings). */
    fun change(id: String, change: (CollageNode) -> CollageNode) = Command { p ->
        p.updateNode(id) { n -> (n as? CollageNode)?.let(change) ?: n }
    }
}
