package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/** v24: one line of subtitles and when it's on screen. */
@Serializable
data class SubtitleLine(
    val id: String = newId(),
    val text: String,
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(startMs >= 0) { "A line cannot start before the design" }
        require(endMs > startMs) { "A line must end after it starts" }
    }
}

/**
 * v24: the words shown over a Reel, line after line, all in one style. They aren't layers: they're
 * always on top, and stay in their place when layers change.
 */
@Serializable
data class Subtitles(
    /** In order, never two at once. */
    val lines: List<SubtitleLine>,
    val style: TypeStyle,
    /** How far down the slide their middle is: 0 its top, 1 its bottom. */
    val place: Float = DEFAULT_PLACE,
    /** Kept, but not shown. */
    val hidden: Boolean = false,
) {
    /** The line on screen at [timeMs], or null between lines. */
    fun at(timeMs: Long): SubtitleLine? = if (hidden) null else lines.lastOrNull { it.startMs <= timeMs }?.takeIf { timeMs < it.endMs && it.text.isNotBlank() }

    /**
     * [line] as a text layer on a slide of [slide], centered on [place] and always wholly on the
     * slide. [height] is how tall a text layer really is; words that would take more than
     * [MOST_SHARE] of the slide are made smaller.
     */
    fun layer(line: SubtitleLine, slide: PixelSize, height: (TextNode) -> Float): TextNode {
        val w = slide.width * WIDTH_SHARE
        val side = style.background?.let { maxOf(it.left, it.right) } ?: 0f
        fun node(size: Float) = TextNode(
            id = LAYER_ID, name = "Subtitle", size = Size((w - 2 * side).coerceAtLeast(1f), size * style.lineHeight), text = line.text,
            transform = Transform(position = Animatable(Vec2(slide.width / 2f, slide.height * place))), style = style.copy(size = size),
        )
        var size = style.size
        var made = node(size)
        var h = height(made)
        while (h > slide.height * MOST_SHARE && size > style.size * 0.3f) {
            size *= 0.92f
            made = node(size)
            h = height(made)
        }
        val above = h / 2f + (style.background?.top ?: 0f)
        val below = h / 2f + (style.background?.bottom ?: 0f)
        val y = (slide.height * place).coerceAtMost(slide.height - below).coerceAtLeast(above)
        return made.copy(size = Size(made.size.width, h), transform = Transform(position = Animatable(Vec2(slide.width / 2f, y))))
    }

    companion object {
        /** Below the middle, clear of the words and buttons Instagram puts at the bottom of a Reel. */
        const val DEFAULT_PLACE = 0.68f

        /** How much of the slide's width a line may take, and how much of its height. */
        const val WIDTH_SHARE = 0.82f
        const val MOST_SHARE = 0.34f

        /** The drawn line's layer id: never one of the design's own layers. */
        const val LAYER_ID = "subtitle"
    }
}
