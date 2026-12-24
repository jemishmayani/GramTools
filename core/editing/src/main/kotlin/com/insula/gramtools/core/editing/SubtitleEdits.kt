package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.SubtitleLine
import com.insula.gramtools.core.model.Subtitles
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.newId

/** How subtitles can look. Their colors and font carry brand roles, so a Brand Kit restyles them. */
enum class SubtitleLook(val label: String) {
    BRAND("Brand box"), DARK("Dark box"), LIGHT("Light box"), OUTLINE("Outline"),
}

/** Edits to a design's subtitles ([Subtitles]): their words, when each line shows, and how they look. */
object SubtitleEdits {
    private const val SHORTEST = SubtitleText.SHORTEST_MS

    /** Subtitles are for a design of one slide. One that got more slides afterwards keeps them on its first, where they can still be changed. */
    fun fits(p: Project): Boolean = p.slides.size == 1 || p.subtitles != null

    /** The parts of the design someone speaks in: its recordings, else all of it. */
    fun spoken(p: Project): List<LongRange> {
        val len = p.timeline.durationMs
        val voices = p.voice.filter { !it.silent }.mapNotNull { v ->
            val end = minOf(len, TimelineEdits.musicEnd(p, v))
            if (end - v.startMs > SHORTEST) v.startMs..end else null
        }.sortedBy { it.first }
        // One recording over another counts once.
        val apart = mutableListOf<LongRange>()
        voices.forEach { r ->
            val last = apart.lastOrNull()
            if (last != null && r.first <= last.last) apart[apart.lastIndex] = last.first..maxOf(last.last, r.last) else apart += r
        }
        return apart.ifEmpty { listOf(0L..len) }
    }

    /** [words] as the design's subtitles, over the parts someone speaks in (a subtitle file at its own times). Their look stays as it is. */
    fun setWords(words: String) = Command { p ->
        val read = SubtitleText.read(words)
        if (read.lines.isEmpty()) return@Command p
        val times = read.times
        val timed = if (p.timeline.durationMs > 0L) p else p.copy(timeline = p.timeline.copy(durationMs = stillLength(read)))
        val lines = if (times != null) ordered(read.lines.zip(times) { l, t -> SubtitleLine(newId(), l, t.first, t.last + 1) })
        else SubtitleText.spread(read.lines, spoken(timed))
        if (lines.isEmpty()) return@Command p
        timed.copy(subtitles = p.subtitles?.copy(lines = lines, hidden = false) ?: Subtitles(lines, style(p, SubtitleLook.BRAND)))
    }

    /** How long a still design becomes: long enough to read [read] aloud. */
    private fun stillLength(read: SubtitleText.Read): Long =
        (read.times?.maxOf { it.last + 1 } ?: read.lines.sumOf { it.length * 65L + 500L }).coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)

    /** Lines in order, each over before the next begins. */
    private fun ordered(lines: List<SubtitleLine>): List<SubtitleLine> {
        val sorted = lines.sortedBy { it.startMs }.distinctBy { it.startMs }
        return sorted.mapIndexed { i, l -> sorted.getOrNull(i + 1)?.let { n -> if (l.endMs > n.startMs) l.copy(endMs = n.startMs) else l } ?: l }
    }

    private fun Project.changed(change: (Subtitles) -> Subtitles?): Project {
        val s = subtitles ?: return this
        val next = change(s)?.takeIf { it.lines.isNotEmpty() }
        return if (next == s) this else copy(subtitles = next)
    }

    fun setText(id: String, text: String) = Command { p ->
        p.changed { s -> s.copy(lines = s.lines.map { if (it.id == id) it.copy(text = text.replace('\n', ' ')) else it }) }
    }

    /** Line [id] on screen from [startMs] to [endMs], kept between the lines beside it and at least [SHORTEST] long. */
    fun setTimes(id: String, startMs: Long, endMs: Long) = Command { p ->
        p.changed { s ->
            val i = s.lines.indexOfFirst { it.id == id }
            if (i < 0) return@changed s
            val from = s.lines.getOrNull(i - 1)?.endMs ?: 0L
            val to = s.lines.getOrNull(i + 1)?.startMs ?: maxOf(p.timeline.durationMs, s.lines[i].endMs)
            val least = minOf(SHORTEST, to - from)
            val start = startMs.coerceIn(from, to - least)
            s.copy(lines = s.lines.toMutableList().also { it[i] = it[i].copy(startMs = start, endMs = endMs.coerceIn(start + least, to)) })
        }
    }

    /**
     * Where line [id] begins, for lines that follow straight on: the one before it ends there too, so
     * the words change at one moment. [together] says whether they do, for a drag that only touches
     * the line before on its way.
     */
    fun setStart(id: String, ms: Long, together: Boolean? = null) = Command { p ->
        p.changed { s ->
            val i = s.lines.indexOfFirst { it.id == id }
            if (i < 0) return@changed s
            val before = s.lines.getOrNull(i - 1)
            val me = s.lines[i]
            val joined = before != null && before.endMs == me.startMs && together != false
            val earliest = if (before == null) 0L else if (joined) before.startMs + minOf(SHORTEST, before.endMs - before.startMs) else before.endMs
            val latest = me.endMs - minOf(SHORTEST, me.endMs - me.startMs)
            val at = ms.coerceIn(minOf(earliest, latest), latest)
            s.copy(lines = s.lines.toMutableList().also {
                it[i] = me.copy(startMs = at)
                if (before != null && joined) it[i - 1] = before.copy(endMs = at)
            })
        }
    }

    /** All lines [byMs] later (earlier when negative), none before the design's start. */
    fun moveAll(byMs: Long) = Command { p ->
        p.changed { s ->
            val by = maxOf(byMs, -s.lines.first().startMs)
            if (by == 0L) s else s.copy(lines = s.lines.map { it.copy(startMs = it.startMs + by, endMs = it.endMs + by) })
        }
    }

    /**
     * The lines from [first] on begin at [starts] (as tapped along to the design), each on screen until the
     * next begins; the last of them for as long as it was. Lines after those move along with it, closer
     * together when they'd otherwise come after the end of the design, where nobody would see them.
     */
    fun tapped(first: Int, starts: List<Long>) = Command { p ->
        p.changed { s ->
            if (starts.isEmpty() || first !in s.lines.indices) return@changed s
            // Two taps at once still leave each line a moment.
            val at = starts.take(s.lines.size - first).fold(listOf<Long>()) { done, t -> done + maxOf(t, (done.lastOrNull() ?: (0L - 100L)) + 100L) }
            val before = s.lines.take(first).filter { it.startMs < at.first() }.map { if (it.endMs > at.first()) it.copy(endMs = at.first()) else it }
            val timed = at.mapIndexed { i, t ->
                val l = s.lines[first + i]
                l.copy(startMs = t, endMs = at.getOrNull(i + 1) ?: (t + (l.endMs - l.startMs)))
            }
            val rest = s.lines.drop(first + at.size)
            val shift = rest.firstOrNull()?.let { maxOf(0L, timed.last().endMs - it.startMs) } ?: 0L
            val moved = rest.map { it.copy(startMs = it.startMs + shift, endMs = it.endMs + shift) }
            val end = p.timeline.durationMs
            val last = timed.last()
            if (end <= 0L || (moved.lastOrNull() ?: last).endMs <= end) return@changed s.copy(lines = before + timed + moved)
            // Room is made for them from the last tapped line, which keeps a moment itself.
            val from = if (moved.isEmpty()) end else minOf(moved.first().startMs, end - moved.size * SHORTEST).coerceAtLeast(last.startMs + 100L)
            if (from > end - moved.size * 100L || last.startMs + 100L > end) return@changed s.copy(lines = before + timed + moved)
            val span = moved.lastOrNull()?.let { it.endMs - moved.first().startMs } ?: 1L
            fun closer(ms: Long) = from + (ms - moved.first().startMs) * (end - from) / span
            s.copy(lines = before + timed.dropLast(1) + last.copy(endMs = minOf(last.endMs, from)) + moved.map { it.copy(startMs = closer(it.startMs), endMs = closer(it.endMs)) })
        }
    }

    /** A line of [text] at [atMs], in the room there is. Null-op where a line already is. */
    fun addLine(id: String, text: String, atMs: Long) = Command { p ->
        p.changed { s ->
            if (s.lines.any { atMs >= it.startMs && atMs < it.endMs }) return@changed s
            val until = s.lines.firstOrNull { it.startMs > atMs }?.startMs ?: maxOf(p.timeline.durationMs, atMs + SHORTEST)
            if (until - atMs < SHORTEST) return@changed s
            s.copy(lines = (s.lines + SubtitleLine(id, text, atMs, minOf(until, atMs + 2_000L))).sortedBy { it.startMs })
        }
    }

    fun removeLine(id: String) = Command { p -> p.changed { s -> s.copy(lines = s.lines.filter { it.id != id }) } }

    val remove = Command { p -> if (p.subtitles == null) p else p.copy(subtitles = null) }

    fun setHidden(hidden: Boolean) = Command { p -> p.changed { it.copy(hidden = hidden) } }

    fun setPlace(place: Float) = Command { p -> p.changed { it.copy(place = place.coerceIn(0.05f, 0.95f)) } }

    fun setSize(size: Float) = Command { p -> p.changed { s -> s.copy(style = lookOf(p, s)?.let { style(p, it, s.style.font, size) } ?: sized(s.style, size)) } }

    fun setLook(look: SubtitleLook) = Command { p -> p.changed { it.copy(style = style(p, look, it.style.font, it.style.size)) } }

    /** The look [s] has, or null when none of them. */
    fun lookOf(p: Project, s: Subtitles): SubtitleLook? = SubtitleLook.entries.firstOrNull { style(p, it, s.style.font, s.style.size) == s.style }

    /** How big subtitles start out, as a share of the slide's width. */
    const val SIZE_SHARE = 0.062f

    private fun sized(s: TypeStyle, size: Float): TypeStyle {
        val k = size / s.size
        return s.copy(
            size = size,
            stroke = s.stroke?.let { it.copy(width = it.width * k) },
            background = s.background?.let { b ->
                fun Float?.by() = this?.let { it * k }
                b.copy(padding = b.padding * k, cornerRadius = b.cornerRadius * k, paddingLeft = b.paddingLeft.by(), paddingTop = b.paddingTop.by(), paddingRight = b.paddingRight.by(), paddingBottom = b.paddingBottom.by())
            },
        )
    }

    /** The heading font the design already uses, else a clear bold one. */
    private fun fontOf(p: Project): FontRef {
        fun texts(nodes: List<Node>): List<TextNode> = nodes.flatMap { n -> if (n is TextNode) listOf(n) else if (n is GroupNode) texts(n.children) else emptyList() }
        return texts(p.layers).firstOrNull { it.style.font.role == FontRole.HEADING }?.style?.font ?: FontRef(family = "inter", weight = 700, role = FontRole.HEADING)
    }

    private val White = Color(0xFFFFFFFF.toInt())
    private val Ink = Color(0xFF14181F.toInt())
    private val Blue = Color(0xFF1D4ED8.toInt())

    /** [look] in the design's own colors: its palette when it has one. */
    fun style(p: Project, look: SubtitleLook, font: FontRef = fontOf(p), size: Float = p.slideSize.width * SIZE_SHARE): TypeStyle {
        fun solid(c: Color, role: ColorRole? = null) = Fill.Solid(c, role = role)
        fun box(c: Color, role: ColorRole? = null, alpha: Int = 255): TextBackground {
            val color = Color((alpha shl 24) or (c.argb and 0x00FFFFFF))
            return TextBackground(color, padding = size * 0.4f, cornerRadius = size * 0.3f, paddingTop = size * 0.2f, paddingBottom = size * 0.2f, fill = solid(color, role))
        }
        val base = TypeStyle(font = font, size = size, lineHeight = 1.18f)
        return when (look) {
            SubtitleLook.BRAND -> {
                val back = p.palette[ColorRole.PRIMARY] ?: Blue
                base.copy(fill = solid(over(back)), background = box(back, ColorRole.PRIMARY))
            }
            SubtitleLook.DARK -> base.copy(fill = solid(White), background = box(Ink, alpha = 200))
            SubtitleLook.LIGHT -> base.copy(fill = solid(Ink), background = box(White, alpha = 235))
            SubtitleLook.OUTLINE -> base.copy(fill = solid(White), stroke = Border(size * 0.09f, Ink, position = BorderPosition.OUTSIDE))
        }
    }

    /** White or near-black, whichever reads better on [back]. */
    private fun over(back: Color): Color = if (ColorTheory.contrast(White, back) >= ColorTheory.contrast(Ink, back) || ColorTheory.contrast(White, back) >= 4.5f) White else Ink

    /** [s] for a slide [k] times the size. */
    internal fun scaled(s: Subtitles, k: Float): Subtitles = s.copy(style = sized(s.style, s.style.size * k))

    /** [s] with [brand]'s colors and font, its words still readable on their box. */
    internal fun branded(s: Subtitles, brand: Brand, fonts: Boolean): Subtitles {
        val background = s.style.background
        val fill = background?.fill?.let { BrandEdits.recolor(it, brand) }
        val recolored = fill != null && fill != background.fill
        val color = (fill as? Fill.Solid)?.color
        return s.copy(style = s.style.copy(
            font = if (fonts) BrandEdits.refont(s.style.font, brand) else s.style.font,
            background = if (recolored) background.copy(fill = fill, color = color ?: background.color) else background,
            fill = if (recolored && color != null) Fill.Solid(over(color)) else s.style.fill,
        ))
    }
}
