package com.insula.gramtools.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.SongPart

/**
 * The song up close, as Instagram's music picker does it: the part sits in a fixed window in the
 * middle and the song slides under it. Drag the song to choose where the part starts; tap a moment
 * outside the window to bring it into the middle. About [SPAN_PARTS] parts of the song show at once,
 * so a few seconds are easy to place. [onMoved] gets each new part; [onDone] fires when the finger lifts.
 */
@Composable
fun SongScroller(
    songMs: Long,
    loudness: FloatArray?,
    part: SongPart,
    markMs: Long?,
    onMoved: (SongPart) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
) {
    val latest by rememberUpdatedState(part)
    val moved by rememberUpdatedState(onMoved)
    val done by rememberUpdatedState(onDone)
    val ink = MaterialTheme.colorScheme.onSurface
    val line = LocalPop.current.line
    val window = Pop.Butter
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics {
                contentDescription = "Song, up close. Drag to choose where the part starts."
                stateDescription = "Starts at ${clockTime(part.fromMs)}"
            }
            .pointerInput(songMs) {
                var startFrom = 0L
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        startFrom = latest.fromMs
                        dragged = 0f
                    },
                    onDragEnd = { done() },
                    onDragCancel = { done() },
                ) { change, dx ->
                    change.consume()
                    dragged += dx
                    val perPx = spanOf(latest.lengthMs, songMs) / size.width
                    // Dragging the song left brings later moments into the window.
                    val from = startFrom - (dragged * perPx).toLong()
                    moved(SongPart(from, from + latest.lengthMs).within(songMs))
                }
            }
            .pointerInput(songMs) {
                detectTapGestures { o ->
                    val p = latest
                    val span = spanOf(p.lengthMs, songMs)
                    val left = p.fromMs - (span - p.lengthMs) / 2
                    val t = left + (o.x / size.width * span).toLong()
                    val from = t - p.lengthMs / 2
                    moved(SongPart(from, from + p.lengthMs).within(songMs))
                    done()
                }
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
        drawRoundRect(window.copy(alpha = 0.45f), Offset(x0, 0f), Size(x1 - x0, h), corner)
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

/** How much of the song the close-up shows: [SPAN_PARTS] parts, at least 10 s, at most the whole song. */
private fun spanOf(partMs: Long, songMs: Long): Long =
    (partMs * SPAN_PARTS).toLong().coerceAtLeast(MIN_SPAN_MS).coerceAtMost(maxOf(songMs, partMs)).coerceAtLeast(1L)

private const val SPAN_PARTS = 2.4f
private const val MIN_SPAN_MS = 10_000L
