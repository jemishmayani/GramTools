package com.insula.gramtools.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.SongPart

/**
 * The song up close, as Instagram's music picker does it: the part sits in a fixed window in the
 * middle and the song slides under it. Slide the song to choose where the part starts; tap a moment
 * outside the window to bring it into the middle. About [SPAN_PARTS] parts of the song show at once,
 * so a few seconds are easy to place. [onStart] fires as a slide begins, [onMoved] gets each new
 * part, and [onDone] fires when the finger lifts.
 */
@Composable
fun SongScroller(
    songMs: Long,
    loudness: FloatArray?,
    part: SongPart,
    markMs: Long?,
    onStart: () -> Unit,
    onMoved: (SongPart) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
) {
    val latest by rememberUpdatedState(part)
    val start by rememberUpdatedState(onStart)
    val moved by rememberUpdatedState(onMoved)
    val done by rememberUpdatedState(onDone)
    val ink = MaterialTheme.colorScheme.onSurface
    val line = LocalPop.current.line
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics {
                contentDescription = "Song, up close. Slide it to choose where the part starts."
                stateDescription = "Starts at ${clockTime(part.fromMs)}"
            }
            .pointerInput(songMs) {
                var startFrom = 0L
                var startX = 0f
                detectSideDrag(
                    onStart = {
                        startFrom = latest.fromMs
                        startX = it.x
                        start()
                    },
                    onMove = {
                        // Sliding the song left brings later moments into the window.
                        val perPx = spanOf(latest.lengthMs, songMs).toFloat() / size.width
                        val from = startFrom - ((it.x - startX) * perPx).toLong()
                        moved(SongPart(from, from + latest.lengthMs).within(songMs))
                    },
                    onEnd = { done() },
                    onTap = { o ->
                        val p = latest
                        val span = spanOf(p.lengthMs, songMs)
                        val left = p.fromMs - (span - p.lengthMs) / 2
                        val t = left + (o.x / size.width * span).toLong()
                        moved(p.around(t, songMs))
                        done()
                    },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        val span = spanOf(part.lengthMs, songMs).toFloat()
        val px = w / span
        // The song moment at the left edge: the window (the part) sits in the middle.
        val left = part.fromMs - (span - part.lengthMs) / 2f
        val x0 = (part.fromMs - left) * px
        val x1 = x0 + part.lengthMs * px
        val corner = CornerRadius(10.dp.toPx())
        drawRoundRect(Pop.Butter.copy(alpha = 0.45f), Offset(x0, 0f), Size(x1 - x0, h), corner)
        val l = loudness
        if (l != null && l.isNotEmpty()) {
            val step = 3.dp.toPx()
            val bar = 2.dp.toPx()
            var x = 0f
            while (x < w) {
                val t = left + x / px
                if (t >= 0f && t < songMs) {
                    val i = (t / songMs * l.size).toInt().coerceIn(0, l.size - 1)
                    val bh = l[i] * h * 0.8f
                    val inside = x + bar >= x0 && x <= x1
                    drawRect(if (inside) ink else ink.copy(alpha = 0.28f), Offset(x, (h - bh) / 2f), Size(bar, bh))
                }
                x += step
            }
        }
        // The window's frame, and the playing line inside it.
        drawRoundRect(line, Offset(x0, 0f), Size(x1 - x0, h), corner, style = Stroke(width = Pop.Outline.toPx()))
        markMs?.let { m ->
            val mx = (m - left) * px
            if (mx in x0..x1) drawLine(Pop.Pink, Offset(mx, 0f), Offset(mx, h), strokeWidth = 3.dp.toPx())
        }
        // The song's start and end, when they're in view.
        listOf(0f, songMs.toFloat()).forEach { edge ->
            val ex = (edge - left) * px
            if (ex in 0f..w) drawLine(ink.copy(alpha = 0.5f), Offset(ex, h * 0.15f), Offset(ex, h * 0.85f), strokeWidth = 1.dp.toPx())
        }
    }
}

/**
 * The whole song in one strip, with the part as a block on it. Touch or slide anywhere and the part
 * goes there, keeping its length: there are no handles, so a finger can't change the length by
 * mistake. The callbacks are [SongScroller]'s.
 */
@Composable
fun SongOverview(
    songMs: Long,
    loudness: FloatArray?,
    part: SongPart,
    markMs: Long?,
    onStart: () -> Unit,
    onMoved: (SongPart) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    val latest by rememberUpdatedState(part)
    val start by rememberUpdatedState(onStart)
    val moved by rememberUpdatedState(onMoved)
    val done by rememberUpdatedState(onDone)
    val ink = MaterialTheme.colorScheme.onSurface
    val line = LocalPop.current.line
    val total = songMs.coerceAtLeast(1L)
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics {
                contentDescription = "Whole song. Tap or slide to move the part."
                stateDescription = "${clockTime(part.fromMs)} to ${clockTime(part.toMs)}"
            }
            .pointerInput(total) {
                // Where in the part the finger holds it: a slide that begins on the block doesn't make it jump.
                var hold = 0L
                fun at(o: Offset) = (o.x / size.width * total).toLong()
                detectSideDrag(
                    onStart = {
                        val p = latest
                        hold = if (at(it) in p.fromMs..p.toMs) at(it) - p.fromMs else p.lengthMs / 2
                        start()
                    },
                    onMove = {
                        val from = at(it) - hold
                        moved(SongPart(from, from + latest.lengthMs).within(total))
                    },
                    onEnd = { done() },
                    onTap = {
                        moved(latest.around(at(it), total))
                        done()
                    },
                )
            },
    ) {
        val x0 = part.fromMs.toFloat() / total * size.width
        val x1 = part.toMs.toFloat() / total * size.width
        val corner = CornerRadius(8.dp.toPx())
        drawRoundRect(Pop.Butter, Offset(x0, 0f), Size(x1 - x0, size.height), corner)
        drawWaveform(loudness, ink.copy(alpha = 0.45f))
        drawRoundRect(line, Offset(x0, 0f), Size(x1 - x0, size.height), corner, style = Stroke(width = Pop.Outline.toPx()))
        markMs?.let { m ->
            val x = m.toFloat() / total * size.width
            drawLine(Pop.Pink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** A song's loudness as bars across the strip. */
private fun DrawScope.drawWaveform(peaks: FloatArray?, color: Color) {
    val p = peaks ?: return
    if (p.isEmpty()) return
    val bars = (size.width / 4.dp.toPx()).toInt().coerceAtLeast(10)
    val bw = size.width / bars
    for (i in 0 until bars) {
        // The average, not the loudest: next to each other the loudest moments all look the same.
        val slots = i * p.size / bars until ((i + 1) * p.size / bars).coerceAtLeast(i * p.size / bars + 1)
        val v = slots.map { p[it.coerceAtMost(p.size - 1)] }.average().toFloat()
        val h = v.coerceIn(0.04f, 1f) * size.height * 0.8f
        drawRect(color, Offset(i * bw + bw * 0.2f, (size.height - h) / 2f), Size(bw * 0.6f, h))
    }
}

/** How much of the song the close-up shows: [SPAN_PARTS] parts, at least 10 s, at most the whole song. */
private fun spanOf(partMs: Long, songMs: Long): Long =
    (partMs * SPAN_PARTS).toLong().coerceAtLeast(MIN_SPAN_MS).coerceAtMost(maxOf(songMs, partMs)).coerceAtLeast(1L)

private const val SPAN_PARTS = 2.4f
private const val MIN_SPAN_MS = 10_000L
