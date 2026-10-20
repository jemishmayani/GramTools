package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import kotlin.math.ceil
import kotlin.math.max

/** A template's colors, one per brand role (hex without #). Apply brand swaps them for the kit's. */
data class TemplatePalette(
    val primary: String,
    val secondary: String,
    val accent: String,
    val background: String,
    val text: String,
) {
    fun hex(role: ColorRole) = when (role) {
        ColorRole.PRIMARY -> primary
        ColorRole.SECONDARY -> secondary
        ColorRole.ACCENT -> accent
        ColorRole.BACKGROUND -> background
        ColorRole.TEXT -> text
    }

    fun color(role: ColorRole): Color = Color.fromHex("#FF" + hex(role))

    companion object {
        val Sunset = TemplatePalette("FF6B4A", "FFB347", "2D1B4E", "FFF4EC", "2D1B4E")
        val Ocean = TemplatePalette("1E5EFF", "00C2D1", "FFD166", "F2F7FF", "0B1B3F")
        val Forest = TemplatePalette("2F6F4E", "A7C957", "E9C46A", "FAF7F0", "1B2A21")
        val Mono = TemplatePalette("111111", "4A4A4A", "FF3B30", "FFFFFF", "111111")
        val Berry = TemplatePalette("C2185B", "7B1FA2", "FFC107", "FFF0F6", "2A0A1F")
        val Sand = TemplatePalette("C08552", "8C5A3C", "E07A5F", "FFF9F2", "3B2A20")
        val Neon = TemplatePalette("7CFF6B", "00E5FF", "FF2BD6", "0D0D12", "FFFFFF")
        val Pastel = TemplatePalette("7B9CFF", "FFB4E6", "FFD166", "FFFFFF", "2B2D42")
    }
}

/** A heading and body font pairing (bundled families only, so every template works offline). */
data class TemplateFonts(val heading: String, val headingWeight: Int, val body: String, val bodyWeight: Int = 400) {
    companion object {
        val Modern = TemplateFonts("montserrat", 800, "inter")
        val Editorial = TemplateFonts("playfairdisplay", 700, "lora")
        val Poster = TemplateFonts("bebasneue", 400, "worksans")
        val Friendly = TemplateFonts("poppins", 700, "poppins")
        val Elegant = TemplateFonts("dmserifdisplay", 400, "dmsans")
        val Loud = TemplateFonts("anton", 400, "rubik")
        val Fashion = TemplateFonts("abrilfatface", 400, "raleway")
        val Tech = TemplateFonts("spacegrotesk", 700, "spacegrotesk")
        val Clean = TemplateFonts("outfit", 700, "outfit")
    }
}

/**
 * A small drawing kit for the built-in templates. Positions are per slide (0,0 = the slide's top
 * left); every color is tagged with a brand role and every font with heading/body, so Apply brand
 * restyles the whole template. Sample text and photo spots are placeholders.
 */
class TemplateKit(
    val kind: ProjectKind,
    val width: Int,
    val height: Int,
    val slideCount: Int,
    val palette: TemplatePalette,
    val fonts: TemplateFonts,
) {
    private val layers = mutableListOf<Node>()
    private var counter = 0
    var background: Fill = solid(ColorRole.BACKGROUND)

    private fun nextId(prefix: String) = "$prefix${++counter}"

    private fun at(slide: Int, left: Float, top: Float, w: Float, h: Float, rotation: Float = 0f) =
        Transform(position = Animatable(Vec2(slide * width + left + w / 2f, top + h / 2f)), rotation = Animatable(rotation))

    fun solid(role: ColorRole, alpha: Int = 255): Fill.Solid {
        val c = palette.color(role)
        return Fill.Solid(Color((alpha shl 24) or (c.argb and 0x00FFFFFF)), role = role)
    }

    fun gradient(from: ColorRole, to: ColorRole, angle: Float = 135f): Fill =
        Fill.LinearGradient(listOf(GradientStop(0f, palette.color(from), from), GradientStop(1f, palette.color(to), to)), angleDegrees = angle)

    fun softShadow(alpha: Int = 0x30, blur: Float = 40f, dy: Float = 18f) =
        Shadow(Color((alpha shl 24) or 0x000000), blur = blur, offset = Vec2(0f, dy))

    fun rect(
        slide: Int, left: Float, top: Float, w: Float, h: Float, fill: Fill,
        corner: Float = 0f, ellipse: Boolean = false, rotation: Float = 0f, shadow: Shadow? = null, border: Border? = null,
    ) {
        layers += ShapeNode(
            id = nextId("s"), name = if (ellipse) "Ellipse" else "Rectangle", size = Size(w, h), transform = at(slide, left, top, w, h, rotation),
            shape = if (ellipse) ShapeType.ELLIPSE else ShapeType.RECT, fill = fill, cornerRadius = corner, shadow = shadow, border = border,
        )
    }

    fun outline(role: ColorRole, width: Float, position: BorderPosition = BorderPosition.INSIDE) =
        Border(width, palette.color(role), position, fill = solid(role))

    @Suppress("LongParameterList")
    fun text(
        slide: Int, left: Float, top: Float, w: Float, words: String,
        size: Float, heading: Boolean = true, color: ColorRole = ColorRole.TEXT,
        align: TextAlign = TextAlign.CENTER, lineHeight: Float = 1.15f, letterSpacing: Float = 0f,
        weight: Int? = null, box: ColorRole? = null, boxPadding: Float = 28f, boxCorner: Float = 999f,
        sample: Boolean = true, rotation: Float = 0f,
    ) {
        val font = FontRef(
            family = if (heading) fonts.heading else fonts.body,
            weight = weight ?: if (heading) fonts.headingWeight else fonts.bodyWeight,
            role = if (heading) FontRole.HEADING else FontRole.BODY,
        )
        // A rough height; the app measures the real one when the template is used.
        val charsPerLine = max(1f, w / (size * 0.55f))
        val lines = words.split('\n').sumOf { line -> max(1, ceil(line.length / charsPerLine).toInt()) }
        val h = lines * size * lineHeight
        layers += TextNode(
            id = nextId("t"), size = Size(w, h), transform = at(slide, left, top, w, h, rotation),
            text = words, placeholder = sample,
            style = TypeStyle(
                font = font, size = size, fill = solid(color), align = align, lineHeight = lineHeight, letterSpacing = letterSpacing,
                background = box?.let { r -> TextBackground(palette.color(r), padding = boxPadding, cornerRadius = boxCorner, fill = solid(r)) },
            ),
        )
    }

    fun photo(
        slide: Int, left: Float, top: Float, w: Float, h: Float,
        mask: MaskShape = MaskShape.RECT, corner: Float = 0f, square: Boolean = false,
        border: Border? = null, shadow: Shadow? = null, rotation: Float = 0f,
    ) {
        layers += ImageNode(
            id = nextId("p"), name = "Photo spot", assetId = "", size = Size(w, h), transform = at(slide, left, top, w, h, rotation),
            placeholder = true, mask = mask, cornerRadius = corner, maskSquare = square, border = border, shadow = shadow,
        )
    }

    fun build(name: String, now: Long = 0L): Project = Project(
        id = "template", name = name, createdAt = now, updatedAt = now, kind = kind,
        slideSize = PixelSize(width, height), slides = List(slideCount) { Slide("slide-${it + 1}") },
        background = background, layers = layers.toList(),
        palette = ColorRole.entries.associateWith { palette.color(it) },
    )
}
