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
    /** v16: an outline around the box (like a shape's border), inside, centered or outside its edge. */
    val border: Border? = null,
    /** v16: a soft shadow under the box (the text's own shadow stays on the letters). */
    val shadow: Shadow? = null,
    /** v16: an oval box instead of a (rounded) rectangle, e.g. from a converted ellipse. */
    val ellipse: Boolean = false,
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
    /**
     * Older whole-text highlight. Projects convert it into a [TextMark] (v12); it remains only so
     * text styles saved before that still read and draw.
     */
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
    /** v11: highlights on parts of the text. */
    val marks: List<TextMark> = emptyList(),
    /** v12: bold, italic, underline and strike on parts of the text. */
    val formats: List<TextFormat> = emptyList(),
    /** v19: how the layer animates in, out and while shown; null = it doesn't. */
    override val animation: LayerAnimation? = null,
) : Node

/**
 * v11/v12: a highlight on part of a text layer: characters [start] until [end]. Any number; they
 * move with their words when the text is edited.
 */
@Serializable
data class TextMark(
    val id: String = newId(),
    val start: Int,
    val end: Int,
    val fill: Fill = Fill.Solid(Color.fromHex("#FFFACC15")),
    /** Share of the line's height the highlight covers (from the bottom). */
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

/**
 * v12: text formatting on characters [start] until [end]: bold, italic, underline, strike, in
 * any combination. Underline and strike lines can have their own color and thickness.
 */
@Serializable
data class TextFormat(
    val id: String = newId(),
    val start: Int,
    val end: Int,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** v13: underline color (null = the text's own), thickness (1 = normal) and distance below the baseline (1 = normal). */
    val underlineColor: Color? = null,
    val underlineThickness: Float = 1f,
    val underlineOffset: Float = 1f,
    /** v13: strike color (null = the text's own), thickness (1 = normal) and height (0 = middle of lowercase letters). */
    val strikeColor: Color? = null,
    val strikeThickness: Float = 1f,
    val strikeOffset: Float = 0f,
) {
    val isPlain: Boolean get() = !bold && !italic && !underline && !strike
}
