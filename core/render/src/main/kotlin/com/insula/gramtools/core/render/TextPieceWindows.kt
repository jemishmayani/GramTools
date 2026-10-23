package com.insula.gramtools.core.render

import android.graphics.RectF
import com.insula.gramtools.core.model.TextSplit
import java.text.BreakIterator

/**
 * Where each letter, word or line of laid-out text sits, for animating them one by one.
 * [glyphs] is the piece's own extent; [clip] is its window: windows of neighbouring pieces meet
 * half way between them, and the outer ones reach far out, so together they cover the whole text
 * (box, outline and shadow included) exactly once.
 */
class TextPieceWindow(val glyphs: RectF, val clip: RectF)

object TextPieceWindows {
    private var lastLaid: LaidOutText? = null
    private var lastSplit: TextSplit? = null
    private var last: List<TextPieceWindow> = emptyList()

    /** Pieces in reading order (whitespace isn't a piece). Main-thread cache of the last text asked for. */
    @Synchronized
    fun of(laid: LaidOutText, split: TextSplit, far: Float): List<TextPieceWindow> {
        if (laid === lastLaid && split == lastSplit) return last
        val made = compute(laid, split, far)
        lastLaid = laid
        lastSplit = split
        last = made
        return made
    }

    private class Piece(val line: Int, val left: Float, val right: Float)

    private fun compute(laid: LaidOutText, split: TextSplit, far: Float): List<TextPieceWindow> {
        val layout = laid.layout
        val text = laid.layout.text.toString()
        val pieces = ArrayList<Piece>()
        fun span(start: Int, end: Int) {
            if (end <= start || text.substring(start, end).isBlank()) return
            val line = layout.getLineForOffset(start)
            val visibleEnd = layout.getLineVisibleEnd(line)
            val a = layout.getPrimaryHorizontal(start)
            val b = if (end >= visibleEnd) layout.getLineRight(line) else layout.getPrimaryHorizontal(end)
            pieces += Piece(line, minOf(a, b), maxOf(a, b))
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
                    pieces += Piece(line, layout.getLineLeft(line), layout.getLineRight(line))
                }
            }
        }
        val lastLine = layout.lineCount - 1
        return pieces.mapIndexed { i, p ->
            val sameLine = pieces.withIndex().filter { it.value.line == p.line }.sortedBy { it.value.left }
            val at = sameLine.indexOfFirst { it.index == i }
            val prev = sameLine.getOrNull(at - 1)?.value
            val next = sameLine.getOrNull(at + 1)?.value
            val top = layout.getLineTop(p.line).toFloat()
            val bottom = layout.getLineBottom(p.line).toFloat()
            TextPieceWindow(
                glyphs = RectF(p.left, top, p.right, bottom),
                clip = RectF(
                    prev?.let { (it.right + p.left) / 2f } ?: -far,
                    if (p.line == 0) -far else top,
                    next?.let { (p.right + it.left) / 2f } ?: far,
                    if (p.line == lastLine) far else bottom,
                ),
            )
        }
    }
}
