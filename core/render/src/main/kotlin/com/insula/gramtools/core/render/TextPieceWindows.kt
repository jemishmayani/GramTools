package com.insula.gramtools.core.render

import android.graphics.RectF
import com.insula.gramtools.core.model.TextSplit
import java.text.BreakIterator

/**
 * Where each letter, word or line of laid-out text sits, for animating them one by one.
 * A piece is drawn by showing only its line (characters [lineStart, lineEnd)) between [left] and
 * [right]: neighbours on the same line meet half way between them, so letters keep their kerning
 * and nothing is cut above or below (tall letters on tight lines stay whole). [glyphs] is the
 * piece's own extent, for turning, scaling and wiping it.
 */
class TextPieceWindow(val lineStart: Int, val lineEnd: Int, val left: Float, val right: Float, val glyphs: RectF)

object TextPieceWindows {
    /** Per laid-out text (dropped with it): the pieces for each way of splitting it. */
    private val cache = java.util.WeakHashMap<LaidOutText, MutableMap<TextSplit, List<TextPieceWindow>>>()

    /** Pieces in reading order (whitespace isn't a piece). */
    @Synchronized
    fun of(laid: LaidOutText, split: TextSplit): List<TextPieceWindow> =
        cache.getOrPut(laid) { HashMap() }.getOrPut(split) { compute(laid, split) }

    private class Piece(val start: Int, val end: Int, val line: Int, val left: Float, val right: Float)

    private fun compute(laid: LaidOutText, split: TextSplit): List<TextPieceWindow> {
        val layout = laid.layout
        val text = laid.layout.text.toString()
        val pieces = ArrayList<Piece>()
        fun span(start: Int, end: Int) {
            if (end <= start || text.substring(start, end).isBlank()) return
            val line = layout.getLineForOffset(start)
            val visibleEnd = layout.getLineVisibleEnd(line)
            val a = layout.getPrimaryHorizontal(start)
            val b = if (end >= visibleEnd) layout.getLineRight(line) else layout.getPrimaryHorizontal(end)
            pieces += Piece(start, end, line, minOf(a, b), maxOf(a, b))
        }
        when (split) {
            TextSplit.LETTER -> {
                val it = BreakIterator.getCharacterInstance()
                it.setText(text)
                var start = it.first()
                var end = it.next()
                while (end != BreakIterator.DONE) {
                    span(start, end)
                    start = end
                    end = it.next()
                }
            }
            TextSplit.WORD -> Regex("\\S+").findAll(text).forEach { m -> span(m.range.first, m.range.last + 1) }
            TextSplit.LINE -> for (line in 0 until layout.lineCount) {
                if (layout.getLineVisibleEnd(line) > layout.getLineStart(line)) {
                    pieces += Piece(layout.getLineStart(line), layout.getLineEnd(line), line, layout.getLineLeft(line), layout.getLineRight(line))
                }
            }
        }
        val far = 1e6f
        return pieces.mapIndexed { i, p ->
            val sameLine = pieces.withIndex().filter { it.value.line == p.line }.sortedBy { it.value.left }
            val at = sameLine.indexOfFirst { it.index == i }
            val prev = sameLine.getOrNull(at - 1)?.value
            val next = sameLine.getOrNull(at + 1)?.value
            TextPieceWindow(
                lineStart = layout.getLineStart(p.line),
                lineEnd = layout.getLineEnd(p.line),
                left = prev?.let { (it.right + p.left) / 2f } ?: -far,
                right = next?.let { (p.right + it.left) / 2f } ?: far,
                glyphs = RectF(p.left, layout.getLineTop(p.line).toFloat(), p.right, layout.getLineBottom(p.line).toFloat()),
            )
        }
    }
}
