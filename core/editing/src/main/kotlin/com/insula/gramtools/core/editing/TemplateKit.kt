package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ArrowHead
import com.insula.gramtools.core.model.ArrowStyle
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.HeadStyle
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
        // Every palette follows the same rules, so roles combine safely in any template (and the
        // readability test checks every text): ink TEXT on a light BACKGROUND; deep PRIMARY and
        // SECONDARY that carry BACKGROUND-colored text and read as text on the BACKGROUND; a light
        // ACCENT that carries TEXT-colored text. Neon is the dark version of the same rules.
        val Sunset = TemplatePalette("C2410C", "9D174D", "FDBA74", "FFF7ED", "1C1917")
        val Ocean = TemplatePalette("1D4ED8", "0E7490", "7DD3FC", "F0F9FF", "0B1120")
        val Forest = TemplatePalette("2F5D46", "6B7F3A", "D9C27A", "F7F4EC", "1A231D")
        val Mono = TemplatePalette("18181B", "52525B", "E4E4E7", "FFFFFF", "0A0A0A")
        val Berry = TemplatePalette("9D174D", "6D28D9", "F9A8D4", "FDF2F8", "1F0A16")
        val Sand = TemplatePalette("8A5A3B", "A0522D", "E9C9A1", "FBF6EF", "2B1D14")
        val Neon = TemplatePalette("A3E635", "22D3EE", "C026D3", "0B0B12", "F8FAFC")
        val Pastel = TemplatePalette("4F46E5", "BE185D", "DDD6FE", "FAFAFF", "1E1B4B")
        val Clinic = TemplatePalette("0F766E", "1E3A5F", "A7F3D0", "F2FBF9", "0F1F2E")
        val Coral = TemplatePalette("B93A32", "1F3A5F", "FFD3C2", "FFF8F4", "1B1B2F")
        val Lilac = TemplatePalette("5B3DF5", "8B2FA8", "D9F99D", "FAF9FF", "17132B")
        val Midnight = TemplatePalette("FDE047", "93C5FD", "6D28D9", "0F172A", "F8FAFC")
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
        val Care = TemplateFonts("plusjakartasans", 800, "plusjakartasans")
        val Magazine = TemplateFonts("fraunces", 700, "inter")
        val Grotesque = TemplateFonts("bricolagegrotesque", 800, "dmsans")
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

    /**
     * A label in a rounded box as wide as its words: [left] and [top] are the box's own corner.
     * With [center] the box is centered on [left] instead.
     */
    fun pill(
        slide: Int, left: Float, top: Float, words: String, color: ColorRole, box: ColorRole,
        size: Float = 38f, center: Boolean = false, corner: Float = 999f, letterSpacing: Float = 0f, sample: Boolean = true,
        heading: Boolean = false, padding: Float = 26f, rotation: Float = 0f,
    ) {
        val w = pillTextWidth(words, size, letterSpacing)
        val x = if (center) left - w / 2f else left + padding
        text(
            slide, x, top + padding, w, words, size, heading = heading, color = color, lineHeight = 1.2f, letterSpacing = letterSpacing,
            weight = if (heading) null else 600, box = box, boxPadding = padding, boxCorner = corner, sample = sample, rotation = rotation,
        )
    }

    /** Room for [words] on one line with some to spare, so a brand's wider font still fits. */
    private fun pillTextWidth(words: String, size: Float, letterSpacing: Float): Float {
        val wide = words.count { it.isUpperCase() || it.isDigit() } > words.length / 2
        return words.length * size * ((if (wide) 0.74f else 0.6f) + letterSpacing) + size
    }

    /** Labels side by side, centered on the slide. Each is its words, their color and its box's color. */
    fun pills(slide: Int, top: Float, size: Float, labels: List<Triple<String, ColorRole, ColorRole>>, gap: Float = 18f, padding: Float = 22f) {
        val widths = labels.map { pillTextWidth(it.first, size, 0f) + padding * 2 }
        var x = (width - widths.sum() - gap * (labels.size - 1)) / 2f
        labels.forEachIndexed { i, (words, color, box) ->
            pill(slide, x, top, words, color, box, size = size, padding = padding)
            x += widths[i] + gap
        }
    }

    /** The small spaced-out line above a headline. */
    fun eyebrow(slide: Int, left: Float, top: Float, w: Float, words: String, color: ColorRole, align: TextAlign = TextAlign.START) =
        text(slide, left, top, w, words, 32f, heading = false, color = color, align = align, letterSpacing = 0.22f, weight = 600)

    /** A drawn line through [points] (shares of its box), round at the ends. */
    fun stroke(
        slide: Int, left: Float, top: Float, w: Float, h: Float, color: ColorRole, thickness: Float, points: List<Vec2>,
        name: String = "Line", smooth: Float = 0f, head: ArrowHead = ArrowHead.NONE, rotation: Float = 0f, alpha: Int = 255,
    ) {
        layers += ShapeNode(
            id = nextId("s"), name = name, size = Size(w, h), transform = at(slide, left, top, w, h, rotation),
            shape = ShapeType.ARROW, fill = solid(color, alpha),
            arrow = ArrowStyle(end = HeadStyle(head, size = 3.2f), thickness = thickness, custom = true, points = points, smoothness = smooth),
        )
    }

    /** A tick, drawn so it looks the same in every font. */
    fun tick(slide: Int, left: Float, top: Float, size: Float, color: ColorRole) =
        stroke(slide, left, top, size, size * 0.72f, color, size * 0.17f, listOf(Vec2(0.04f, 0.55f), Vec2(0.36f, 0.94f), Vec2(0.96f, 0.06f)), name = "Tick")

    /** A cross, drawn as two lines. */
    fun cross(slide: Int, left: Float, top: Float, size: Float, color: ColorRole) {
        stroke(slide, left, top, size, size, color, size * 0.18f, listOf(Vec2(0.05f, 0.05f), Vec2(0.95f, 0.95f)), name = "Cross")
        stroke(slide, left, top, size, size, color, size * 0.18f, listOf(Vec2(0.95f, 0.05f), Vec2(0.05f, 0.95f)), name = "Cross")
    }

    /** An arrow pointing right (turn it with [rotation]). */
    fun arrow(slide: Int, left: Float, top: Float, w: Float, color: ColorRole, thickness: Float = 8f, rotation: Float = 0f) =
        stroke(slide, left, top, w, thickness * 4f, color, thickness, listOf(Vec2(0f, 0.5f), Vec2(1f, 0.5f)), name = "Arrow", head = ArrowHead.OPEN, rotation = rotation)

    /** A wavy underline, as if drawn by hand. */
    fun wave(slide: Int, left: Float, top: Float, w: Float, color: ColorRole, thickness: Float = 12f, alpha: Int = 255) =
        stroke(
            slide, left, top, w, thickness * 2.6f, color, thickness,
            List(9) { i -> Vec2(i / 8f, if (i % 2 == 0) 0.85f else 0.15f) }, name = "Wave", smooth = 1f, alpha = alpha,
        )

    /** A see-through to solid shade over the bottom of a photo, so words on it stay readable. */
    fun shade(slide: Int, top: Float, h: Float, role: ColorRole = ColorRole.TEXT) =
        rect(
            slide, 0f, top, width.toFloat(), h,
            Fill.LinearGradient(listOf(GradientStop(0f, solid(role, 0).color, role), GradientStop(0.25f, solid(role, 110).color, role), GradientStop(0.5f, solid(role, 215).color, role), GradientStop(1f, solid(role, 250).color, role)), angleDegrees = 90f),
        )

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

    /** An empty video spot: tapping it picks a clip, which loops to fill the design. */
    fun video(slide: Int, left: Float, top: Float, w: Float, h: Float, corner: Float = 0f, mask: MaskShape = MaskShape.RECT, border: Border? = null) {
        layers += ImageNode(
            id = nextId("v"), name = "Video spot", assetId = "", size = Size(w, h), transform = at(slide, left, top, w, h, 0f),
            placeholder = true, mask = mask, cornerRadius = corner, border = border, video = com.insula.gramtools.core.model.VideoClip(loop = true),
        )
    }

    fun build(name: String, now: Long = 0L): Project = Project(
        id = "template", name = name, createdAt = now, updatedAt = now, kind = kind,
        slideSize = PixelSize(width, height), slides = List(slideCount) { Slide("slide-${it + 1}") },
        background = background, layers = layers.toList(),
        palette = ColorRole.entries.associateWith { palette.color(it) },
    )
}
