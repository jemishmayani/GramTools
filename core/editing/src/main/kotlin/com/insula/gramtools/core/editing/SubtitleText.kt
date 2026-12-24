package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.SubtitleLine
import com.insula.gramtools.core.model.newId

/** Pasted words as subtitle lines: short enough to read at a glance, each on screen about as long as it takes to say. */
object SubtitleText {
    /** The most a line holds: about two rows on a Reel. */
    const val LONGEST = 42

    /** The shortest a line is on screen. */
    const val SHORTEST_MS = 400L

    /** The words and, when what was pasted is a subtitle file, when each is said. */
    data class Read(val lines: List<String>, val times: List<LongRange>? = null)

    private val timing = Regex("(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})[.,](\\d{1,3})\\s*-->\\s*(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})[.,](\\d{1,3})")
    private val space = Regex("\\s+")

    /** Where a sentence ends: also the danda used in Hindi. */
    private const val SENTENCE_ENDS = ".!?\u2026\u0964"
    private const val PAUSES = ",;:\u2013\u2014"
    private const val CLOSERS = "\"'\u201d\u2019)]"

    /**
     * [text] cut into lines: at its own line breaks, then at the ends of sentences, then (when still too
     * long) at a pause or between words. A subtitle file (.srt or .vtt) keeps its lines and times.
     */
    fun read(text: String): Read {
        val clean = text.replace("\r\n", "\n").replace('\r', '\n').replace("\u200b", "").replace("\ufeff", "")
        if (timing.containsMatchIn(clean)) return file(clean)
        return Read(clean.lines().map { it.trim().replace(space, " ") }.filter { it.isNotEmpty() }.flatMap(::cut))
    }

    private fun file(text: String): Read {
        val lines = mutableListOf<String>()
        val times = mutableListOf<LongRange>()
        val all = text.lines()
        var i = 0
        while (i < all.size) {
            val m = timing.find(all[i++]) ?: continue
            fun ms(at: Int): Long {
                val (h, min, s, f) = m.groupValues.subList(at, at + 4)
                return ((h.ifEmpty { "0" }.toLong() * 60 + min.toLong()) * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').toLong()
            }
            val words = mutableListOf<String>()
            // Up to the empty line after it; a file without empty lines, up to the next number or time.
            while (i < all.size && all[i].isNotBlank() && !timing.containsMatchIn(all[i])) words += all[i++].replace(Regex("<[^>]*>|\\{\\\\[^}]*\\}"), "").trim()
            if (i < all.size && all[i].isNotBlank() && words.lastOrNull()?.all(Char::isDigit) == true) words.removeAt(words.lastIndex)
            val said = words.joinToString(" ").replace(space, " ").trim()
            val from = ms(1)
            val to = ms(5)
            if (said.isNotEmpty() && to > from) {
                lines += said
                times += from until to
            }
        }
        return Read(lines, times)
    }

    /** One paragraph as lines of at most [LONGEST] characters. */
    private fun cut(paragraph: String): List<String> {
        if (paragraph.length <= LONGEST) return listOf(paragraph)
        // Sentences first: a line never holds the end of one and the start of the next.
        val sentences = mutableListOf<String>()
        var from = 0
        paragraph.forEachIndexed { i, c ->
            if (c != ' ' || i - from < 4) return@forEachIndexed
            val word = paragraph.substring(from, i).trimEnd { it in CLOSERS }
            // "3. Rest" or "Dr. Shah" doesn't end one.
            val last = word.substringAfterLast(' ')
            if (word.isNotEmpty() && word.last() in SENTENCE_ENDS && !(word.last() == '.' && last.length <= 3 && (last.dropLast(1).all(Char::isDigit) || last.first().isUpperCase()))) {
                sentences += paragraph.substring(from, i).trim()
                from = i + 1
            }
        }
        sentences += paragraph.substring(from).trim()
        return sentences.filter { it.isNotEmpty() }.flatMap(::fit)
    }

    /** One sentence in as few lines as it takes, about even, preferring to break at a pause. */
    private fun fit(sentence: String): List<String> {
        if (sentence.length <= LONGEST) return listOf(sentence)
        val words = sentence.split(' ')
        val n = words.size
        val target = sentence.length.toDouble() / kotlin.math.ceil(sentence.length / LONGEST.toDouble())
        // The breaks that leave the lines closest to even: cost[i] is the best for the words before i.
        val cost = DoubleArray(n + 1) { if (it == 0) 0.0 else Double.MAX_VALUE }
        val back = IntArray(n + 1)
        for (i in 1..n) {
            var length = -1
            for (j in i - 1 downTo 0) {
                length += words[j].length + 1
                // A single word longer than a line stays whole.
                if (length > LONGEST && j < i - 1) break
                if (cost[j] == Double.MAX_VALUE) continue
                val off = (length - target) / target
                val ends = i == n || words[i - 1].last().let { it in PAUSES || it in SENTENCE_ENDS }
                val c = cost[j] + off * off + if (ends) 0.0 else 0.12
                if (c < cost[i]) {
                    cost[i] = c
                    back[i] = j
                }
            }
        }
        val lines = ArrayDeque<String>()
        var i = n
        while (i > 0) {
            lines.addFirst(words.subList(back[i], i).joinToString(" "))
            i = back[i]
        }
        return lines
    }

    /** About how long [line] takes to say, against other lines: its letters, and a breath where it pauses. */
    private fun weight(line: String): Double {
        val said = line.trimEnd { it in CLOSERS }
        val end = said.lastOrNull()
        return line.count { !it.isWhitespace() } + 3.0 + when {
            end == null -> 0.0
            end in SENTENCE_ENDS -> 6.0
            end in PAUSES -> 3.0
            else -> 0.0
        }
    }

    /**
     * [lines] one after another over [spans] (the parts of the design someone speaks in, in order),
     * each as long as its words take. Lines too many for the time all get shorter, never less than one after the other.
     */
    fun spread(lines: List<String>, spans: List<LongRange>): List<SubtitleLine> {
        val room = spans.filter { it.last > it.first }
        val total = room.sumOf { it.last - it.first }
        if (lines.isEmpty() || total < lines.size) return emptyList()
        // From time spoken (0..total) to the design's own time.
        fun at(spoken: Long, end: Boolean): Long {
            var left = spoken
            for (r in room) {
                val length = r.last - r.first
                if (left < length || (end && left == length)) return r.first + left
                left -= length
            }
            return room.last().last
        }
        val weights = lines.map(::weight)
        val all = weights.sum()
        var said = 0.0
        val cuts = LongArray(lines.size + 1)
        weights.forEachIndexed { i, w ->
            said += w
            cuts[i + 1] = maxOf(cuts[i] + 1, (total * said / all).toLong())
        }
        cuts[lines.size] = maxOf(cuts[lines.size - 1] + 1, total)
        return lines.mapIndexed { i, l ->
            val s = at(cuts[i], end = false)
            SubtitleLine(newId(), l, s, maxOf(s + 1, at(cuts[i + 1], end = true)))
        }
    }
}
