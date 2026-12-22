package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId

/** One slide's words: a heading, and what goes under it (either can be empty). */
data class SlideWords(val heading: String, val body: String)

/** A script read as a carousel: its slides, the caption it came with, and how many slides didn't fit. */
data class Script(val slides: List<SlideWords>, val caption: String = "", val leftOut: Int = 0)

/** How a carousel made from text looks. Every color and font carries a brand role, so a Brand Kit restyles it. */
enum class TextCarouselStyle(val label: String) { CLEAN("Clean"), BOLD("Bold"), NUMBERED("Numbered"), EDITORIAL("Editorial") }

/** What [CarouselText.make] made: the design, and which slides (from 0) have so many words that their text is small. */
data class TextCarousel(val project: Project, val crowded: List<Int>)

/**
 * A carousel from a pasted script: each part becomes a slide, its first line the heading. The result
 * is an ordinary design made of text layers.
 */
object CarouselText {
    /** A first line longer than this is a sentence to read, not a heading. */
    private const val HEADING_MAX = 90

    private val divider = Regex("^\\s*([-*_=~\u2013\u2014]\\s*){3,}$")
    private val slideMark = Regex("^\\s*[\\[(#*_]*\\s*(?:slide|page|card)\\s*\\d{1,2}\\s*(?:(?:/|of)\\s*\\d{1,2})?\\s*[\\])*_]*\\s*(?:[:.\\-\u2013\u2014)]\\s*|$)\\**\\s*", RegexOption.IGNORE_CASE)
    private val markdownHeading = Regex("^\\s*#{1,6}\\s+")
    private val numbered = Regex("^\\s*(\\d{1,2})\\s*[.):]\\s+")
    private val bullet = Regex("^\\s*[-*\u2022\u2023\u25e6]\\s+")
    private val captionMark = Regex("^\\s*[#*_]*\\s*caption\\s*[*_]*\\s*[:\\-\u2013]\\s*[*_]*\\s*", RegexOption.IGNORE_CASE)
    private val hashtags = Regex("^\\s*(#[\\p{L}\\p{N}\\p{M}_]+[\\s,]*)+$")
    private val label = Regex("^\\s*[*_]*(?:heading|headline|title|hook|body|text|copy|subtitle|cta)\\s*[*_]*\\s*[:]\\s*[*_]*\\s*", RegexOption.IGNORE_CASE)

    /**
     * Reads [text] as slides. It's cut at lines like "Slide 2:", else at dividers (---), else at
     * Markdown headings, else at empty lines, else (a plain numbered list) at each number. A part
     * that starts "Caption:", or is only hashtags at the end, is the caption instead of a slide.
     */
    fun read(text: String): Script {
        var lines = text.replace("\r\n", "\n").replace('\r', '\n').replace("\u200b", "").lines()
        // The caption runs from its mark to the end, or to the next slide mark or divider.
        var caption = ""
        val from = lines.indexOfFirst { captionMark.containsMatchIn(it) }
        if (from >= 0) {
            val after = lines.drop(from + 1).indexOfFirst { slideMark.containsMatchIn(it) || divider.matches(it) }
            val until = if (after < 0) lines.size else from + 1 + after
            caption = plain((listOf(lines[from].replaceFirst(captionMark, "")) + lines.subList(from + 1, until)).joinToString("\n"))
            lines = lines.take(from) + lines.drop(until)
        }
        fun cutAt(isStart: (String) -> Boolean, keep: Boolean): List<List<String>> {
            val parts = mutableListOf(mutableListOf<String>())
            lines.forEach { l ->
                if (isStart(l)) {
                    parts += mutableListOf<String>()
                    if (keep) parts.last() += l
                } else parts.last() += l
            }
            return parts
        }
        val content = lines.filter { it.isNotBlank() }
        var parts = when {
            lines.count { slideMark.containsMatchIn(it) } >= 2 ->
                cutAt({ slideMark.containsMatchIn(it) }, keep = true).map { p -> p.filterNot { divider.matches(it) }.map { it.replaceFirst(slideMark, "") } }
            lines.any { divider.matches(it) } -> cutAt({ divider.matches(it) }, keep = false)
            lines.count { markdownHeading.containsMatchIn(it) } >= 2 -> cutAt({ markdownHeading.containsMatchIn(it) }, keep = true)
            // A list with nothing between its numbers: each number is a slide.
            content.count { numbered.containsMatchIn(it) } >= 2 && lines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.none { it.isBlank() } ->
                cutAt({ numbered.containsMatchIn(it) }, keep = true)
            else -> cutAt({ it.isBlank() }, keep = false)
        }.map { p -> p.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() } }.filter { p -> p.any { it.isNotBlank() } }
        // Hashtags on their own at the end belong to the caption.
        while (parts.size > 1 && parts.last().all { it.isBlank() || hashtags.matches(it) }) {
            caption = listOf(caption, parts.last().filter { it.isNotBlank() }.joinToString("\n") { it.trim() }).filter { it.isNotEmpty() }.joinToString("\n\n")
            parts = parts.dropLast(1)
        }
        val slides = parts.map(::words).filter { it.heading.isNotEmpty() || it.body.isNotEmpty() }
        return Script(slides.take(NewProjects.MAX_SLIDES), caption.trim(), (slides.size - NewProjects.MAX_SLIDES).coerceAtLeast(0))
    }

    /** One part's heading and body. */
    private fun words(part: List<String>): SlideWords {
        val lines = part.map { it.trim() }
        val first = plain(lines.first { it.isNotEmpty() }.replaceFirst(label, "")).trim()
        val rest = lines.dropWhile { it.isEmpty() }.drop(1).dropWhile { it.isEmpty() }.map { it.replaceFirst(label, "") }
        val restText = plain(rest.joinToString("\n")).trim()
        if (first.length <= HEADING_MAX && !bullet.containsMatchIn(lines.first { it.isNotEmpty() })) {
            // A lone short line is the slide; a lone line of two sentences leads with the first.
            if (restText.isEmpty()) return sentence(first)?.takeIf { it.first.length <= HEADING_MAX * 2 / 3 && it.second.length > it.first.length } ?.let { SlideWords(it.first, it.second) } ?: SlideWords(first, "")
            return SlideWords(first, restText)
        }
        val all = listOf(first, restText).filter { it.isNotEmpty() }.joinToString("\n")
        // One long paragraph: its first sentence leads, when it's short enough to.
        return sentence(all)?.takeIf { it.first.length <= HEADING_MAX }?.let { SlideWords(it.first, it.second) } ?: SlideWords("", all)
    }

    /** [text]'s first sentence and what follows it, or null when it's all one. */
    private fun sentence(text: String): Pair<String, String>? {
        val m = Regex("[.!?\u0964]+[\"'\u201d\u2019)]*\\s+(?=[\\p{Lu}\\p{Lo}\\p{N}\"'\u201c\u2018])").find(text) ?: return null
        // "3. Rest" or "Dr. Shah": not where a sentence ends.
        if (m.range.first < 4) return null
        return text.substring(0, m.range.last + 1).trim() to text.substring(m.range.last + 1).trim()
    }

    /** Words without the marks chat and notes apps put around them. */
    private fun plain(text: String): String = text.lines().joinToString("\n") { l ->
        l.replaceFirst(markdownHeading, "").replaceFirst(bullet, "\u2022 ")
            .replace(Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1"), "$2")
            .replace(Regex("(?<![\\p{L}\\p{N}*])\\*(?=[^\\s*])(.+?)(?<=[^\\s*])\\*(?![\\p{L}\\p{N}*])"), "$1")
            .trimEnd()
    }.replace(Regex("\n{3,}"), "\n\n")

    private class Kit(val palette: TemplatePalette, val fonts: TemplateFonts)

    private fun kit(style: TextCarouselStyle) = when (style) {
        TextCarouselStyle.CLEAN -> Kit(TemplatePalette.Ocean, TemplateFonts.Clean)
        TextCarouselStyle.BOLD -> Kit(TemplatePalette.Berry, TemplateFonts.Friendly)
        TextCarouselStyle.NUMBERED -> Kit(TemplatePalette.Sunset, TemplateFonts.Modern)
        TextCarouselStyle.EDITORIAL -> Kit(TemplatePalette.Sand, TemplateFonts.Editorial)
    }

    private val callToAction = Regex("\\b(follow|save|share|comment|tag|dm|book|call|link in bio|subscribe|message|visit)\\b", RegexOption.IGNORE_CASE)

    /** Smallest size body text is made, in artboard pixels: about what can still be read on a phone. */
    const val SMALLEST = 30f

    /**
     * A carousel of [script]'s slides (at least two; a single one gets an empty slide after it), in
     * [style] and [aspect], restyled to [brand] when there is one. [measure] is a text layer's real
     * height; text that would run off its slide is made smaller until it fits.
     */
    fun make(script: Script, style: TextCarouselStyle, aspect: CarouselAspect, nowMs: Long, brand: Brand? = null, measure: (TextNode) -> Float): TextCarousel {
        val count = script.slides.size.coerceIn(NewProjects.MIN_SLIDES, NewProjects.MAX_SLIDES)
        val kit = kit(style)
        val title = script.slides.firstOrNull()?.let { it.heading.ifEmpty { it.body } }.orEmpty().lines().first().take(60).trim()
        val base = NewProjects.carousel(aspect, count, nowMs, title.ifEmpty { "Carousel from text" })
        val w = base.slideSize.width.toFloat()
        val h = base.slideSize.height.toFloat()
        val margin = w * 0.093f
        fun color(role: ColorRole, alpha: Int = 255) = Fill.Solid(com.insula.gramtools.core.model.Color((alpha shl 24) or (kit.palette.color(role).argb and 0x00FFFFFF)), role = role)
        fun font(heading: Boolean) = FontRef(
            family = if (heading) kit.fonts.heading else kit.fonts.body, weight = if (heading) kit.fonts.headingWeight else kit.fonts.bodyWeight,
            role = if (heading) FontRole.HEADING else FontRole.BODY,
        )
        fun shape(name: String, slide: Int, left: Float, top: Float, sw: Float, sh: Float, fill: Fill, ellipse: Boolean = false) = ShapeNode(
            id = newId(), name = name, size = Size(sw, sh), transform = Transform(position = Animatable(Vec2(slide * w + left + sw / 2f, top + sh / 2f))),
            shape = if (ellipse) ShapeType.ELLIPSE else ShapeType.RECT, fill = fill,
        )
        fun text(name: String, slide: Int, words: String, size: Float, heading: Boolean, role: ColorRole, lineHeight: Float, align: TextAlign = TextAlign.START) = TextNode(
            id = newId(), name = name, size = Size(w - 2 * margin, size * lineHeight), text = words,
            transform = Transform(position = Animatable(Vec2(slide * w + w / 2f, h / 2f))),
            style = TypeStyle(font = font(heading), size = size, fill = color(role), align = align, lineHeight = lineHeight),
        )

        /** One slide's words, stacked once their real heights are known. */
        class Stack(val slide: Int, val ids: List<String>, val gaps: List<Float>, val top: Float, val bottom: Float, val middle: Boolean)

        val layers = mutableListOf<Node>()
        val stacks = mutableListOf<Stack>()
        val slides = base.slides.toMutableList()
        script.slides.forEachIndexed { i, words ->
            val cover = i == 0
            val last = i == script.slides.lastIndex && i > 1 && (words.heading + " " + words.body).let { it.length < 220 && callToAction.containsMatchIn(it) }
            // Slides in a full color, with the words in the background color.
            val dark = when (style) {
                TextCarouselStyle.CLEAN -> cover || last
                TextCarouselStyle.BOLD -> true
                TextCarouselStyle.NUMBERED -> cover || last
                TextCarouselStyle.EDITORIAL -> last
            }
            val fill = if (style == TextCarouselStyle.BOLD && i % 2 == 1) ColorRole.SECONDARY else ColorRole.PRIMARY
            if (dark) slides[i] = slides[i].copy(background = color(fill))
            val ink = if (dark) ColorRole.BACKGROUND else ColorRole.TEXT
            val loud = if (dark) ColorRole.BACKGROUND else ColorRole.PRIMARY
            val align = if (style == TextCarouselStyle.BOLD) TextAlign.CENTER else TextAlign.START
            val ids = mutableListOf<String>()
            val gaps = mutableListOf<Float>()
            fun add(n: TextNode, gapBefore: Float) {
                layers += n
                ids += n.id
                gaps += if (ids.size == 1) 0f else gapBefore
            }
            val number = numbered.find(words.heading)?.takeIf { !cover }
            val heading = if (style == TextCarouselStyle.NUMBERED && number != null) words.heading.substring(number.range.last + 1) else words.heading
            if (style == TextCarouselStyle.NUMBERED && !cover && !last) {
                add(text("Number", i, (number?.groupValues?.get(1) ?: "$i").padStart(2, '0'), 190f, true, ColorRole.PRIMARY, 1f), 0f)
            }
            if (heading.isNotEmpty()) {
                val size = when {
                    cover -> if (heading.length <= 28) 128f else if (heading.length <= 60) 104f else 84f
                    heading.length <= 40 -> 80f
                    else -> 66f
                }
                add(text("Heading", i, heading, size, true, if (cover || dark) ink else loud, 1.1f, align), 24f)
            }
            if (style == TextCarouselStyle.EDITORIAL && heading.isNotEmpty() && words.body.isNotEmpty()) {
                layers += shape("Line", i, margin, 0f, 140f, 5f, color(if (dark) ColorRole.BACKGROUND else ColorRole.ACCENT)).also { ids += it.id; gaps += 38f }
            }
            if (words.body.isNotEmpty()) {
                val size = if (heading.isEmpty()) (if (words.body.length <= 160) 60f else 48f) else if (words.body.length <= 220) 46f else 40f
                add(text("Text", i, words.body, size, false, ink, 1.36f, align), 38f)
            }
            stacks += Stack(i, ids, gaps, h * 0.09f, h * 0.9f, middle = true)
            // Where in the carousel this is, and on the first slide a hint to swipe.
            if (cover) {
                if (count > 1) layers += TextNode(
                    id = newId(), name = "Swipe", size = Size(300f, 36f * 1.2f), text = "Swipe \u2192",
                    transform = Transform(position = Animatable(Vec2(w - margin - 150f, h - margin - 10f))),
                    style = TypeStyle(font = font(false), size = 36f, fill = color(ink), align = TextAlign.END, lineHeight = 1.2f),
                )
            } else if (count <= 12) {
                val gap = 30f
                val start = w / 2f - (count - 1) * gap / 2f - 6f
                for (d in 0 until count) layers += shape("Page dot", i, start + d * gap, h - 74f, 12f, 12f, color(loud, if (d == i) 255 else 80), ellipse = true)
            }
        }
        val plain = base.copy(
            background = color(ColorRole.BACKGROUND), slides = slides, layers = layers, caption = script.caption,
            palette = ColorRole.entries.associateWith { kit.palette.color(it) },
        )
        // The brand first: its fonts decide how tall the words are.
        var project = brand?.let { BrandEdits.apply(it).apply(plain) } ?: plain
        val crowded = mutableListOf<Int>()
        stacks.forEach { stack ->
            val room = stack.bottom - stack.top
            var k = 1f
            var nodes: List<Node>
            var heights: List<Float>
            while (true) {
                nodes = stack.ids.map { id ->
                    val n = requireNotNull(project.layers.firstOrNull { it.id == id })
                    if (n is TextNode && k < 1f) n.copy(style = n.style.copy(size = maxOf(n.style.size * k, if (n.name == "Text") SMALLEST * 0.72f else SMALLEST))) else n
                }
                heights = nodes.map { if (it is TextNode) measure(it) else it.size.height }
                if (heights.sum() + stack.gaps.sum() * k <= room || k < 0.3f) break
                k *= 0.94f
            }
            if (nodes.any { it is TextNode && it.name == "Text" && it.style.size < SMALLEST }) crowded += stack.slide
            val total = heights.sum() + stack.gaps.sum() * k
            var y = stack.top + ((room - total) / 2f).coerceAtLeast(0f)
            val placed = nodes.mapIndexed { i, n ->
                y += stack.gaps[i] * k
                val at = Vec2(n.transform.position.value.x, y + heights[i] / 2f)
                y += heights[i]
                val t = n.transform.copy(position = Animatable(at))
                when (n) {
                    is TextNode -> n.copy(size = Size(n.size.width, heights[i]), transform = t)
                    is ShapeNode -> n.copy(transform = t)
                    else -> n
                }
            }.associateBy { it.id }
            project = project.copy(layers = project.layers.map { placed[it.id] ?: it })
        }
        return TextCarousel(project, crowded)
    }
}
