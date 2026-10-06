package com.insula.gramtools.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class FontSource { BUNDLED, IMPORTED }

/**
 * A font by family, not by file. BUNDLED families use the library id (e.g. "montserrat");
 * IMPORTED families use the imported font's content hash, so re-importing never breaks projects.
 */
@Serializable
data class FontRef(
    val source: FontSource = FontSource.BUNDLED,
    val family: String,
    val weight: Int = 400,
    val italic: Boolean = false,
    /** v9: heading or body brand font, if any. */
    val role: FontRole? = null,
) {
    companion object {
        val Default = FontRef(family = "inter")
    }
}

@Serializable
enum class TextAlign { START, CENTER, END, JUSTIFY }

/** A box behind the whole text. Padding and radius are in artboard pixels. */
@Serializable
data class TextBackground(
    val color: Color,
    val padding: Float = 24f,
    val cornerRadius: Float = 12f,
    /** v5: per-side padding; null uses [padding]. */
    val paddingLeft: Float? = null,
    val paddingTop: Float? = null,
    val paddingRight: Float? = null,
    val paddingBottom: Float? = null,
    /** v5: a gradient instead of [color] when set. */
    val fill: Fill? = null,
    /**
     * v8: the box keeps the layer's own size (like the shape it may have come from) instead of
     * hugging the text; the text wraps inside it, padding as margins, centered top to bottom.
     */
    val keepSize: Boolean = false,
) {
    val left: Float get() = paddingLeft ?: padding
    val top: Float get() = paddingTop ?: padding
    val right: Float get() = paddingRight ?: padding
    val bottom: Float get() = paddingBottom ?: padding
    val paint: Fill get() = fill ?: Fill.Solid(color)
}

/** A marker behind each line of text. Padding is in artboard pixels. */
@Serializable
data class TextHighlight(
    val color: Color,
    val padding: Float = 8f,
    /** v5: a gradient instead of [color] when set. */
    val fill: Fill? = null,
) {
    val paint: Fill get() = fill ?: Fill.Solid(color)
}

/** How a text layer looks. One style per layer (see Phase 3 decisions). */
@Serializable
data class TypeStyle(
    val font: FontRef = FontRef.Default,
    /** Artboard pixels. */
    val size: Float = 64f,
    /** Solid or LinearGradient (gradient text spans the whole text box). */
    val fill: Fill = Fill.Solid(Color.Black),
    val align: TextAlign = TextAlign.CENTER,
    /** Multiple of [size]. */
    val lineHeight: Float = 1.2f,
    /** In em (fractions of [size]). */
    val letterSpacing: Float = 0f,
    /** Outline; INSIDE is drawn as CENTER for text. */
    val stroke: Border? = null,
    val shadow: Shadow? = null,
    val background: TextBackground? = null,
    val highlight: TextHighlight? = null,
    /** -1..1: bends single-line text along an arc (positive arches upward). 0 is straight. */
    val curve: Float = 0f,
) {
    init {
        require(size > 0f) { "Text size must be positive" }
        require(curve in -1f..1f) { "Curve must be within -1..1" }
    }
}

/** A text layer (schema v4). Its width sets wrapping; with [autoHeight] its height follows the text. */
@Serializable
@SerialName("text")
data class TextNode(
    override val id: String,
    override val name: String = "Text",
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val size: Size,
    override val transform: Transform,
    override val opacity: Animatable<Float> = Animatable(1f),
    override val constraints: Constraints = Constraints(),
    override val blend: BlendMode = BlendMode.NORMAL,
    val text: String,
    val style: TypeStyle = TypeStyle(),
    val autoHeight: Boolean = true,
    /** v9: a template spot whose sample text shows faintly until edited. */
    val placeholder: Boolean = false,
    /** v11: markers on parts of the text (highlight, underline, strike, box). */
    val marks: List<TextMark> = emptyList(),
) : Node

/** How a mark shows its words. */
@Serializable
enum class MarkStyle { HIGHLIGHT, UNDERLINE, STRIKE, BOX }

/**
 * v11: a marker on part of a text layer: characters [start] until [end] of its text. Any number
 * of marks; they move with their words when the text is edited.
 */
@Serializable
data class TextMark(
    val id: String = newId(),
    val start: Int,
    val end: Int,
    val style: MarkStyle = MarkStyle.HIGHLIGHT,
    val fill: Fill = Fill.Solid(Color.fromHex("#FFFACC15")),
    /** Highlight/Box: share of the line's height. Underline/Strike: line thickness (1 = normal). */
    val size: Float = 1f,
    val padX: Float = 6f,
    val padY: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val cornerRadius: Float = 6f,
    /** Tilt in degrees, for a hand-drawn look. */
    val angle: Float = 0f,
    val opacity: Float = 1f,
    /** Drawn over the words instead of behind them. */
    val onTop: Boolean = false,
)
