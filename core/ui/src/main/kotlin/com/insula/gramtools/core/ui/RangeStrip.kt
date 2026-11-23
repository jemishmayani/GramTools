package com.insula.gramtools.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Which part of a [RangeStrip] is being dragged. */
enum class RangeGrip { START, END, MOVE }

/**
 * A strip of [totalMs] (a clip's frames or a song's waveform, drawn by [background]) with the part
 * [fromMs]..[toMs] picked out between two handles. Drag a handle to move that edge, or (when
 * [movable]) drag inside the part to slide it, keeping its length. [onChange] gets each new part and
 * the grip that moved; [onDone] when the finger lifts. [markMs] draws a line (where playback is).
 */
@Composable
fun RangeStrip(
    totalMs: Long,
    fromMs: Long,
    toMs: Long,
    onChange: (from: Long, to: Long, grip: RangeGrip) -> Unit,
    onDone: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    minMs: Long = 100L,
    movable: Boolean = false,
    markMs: Long? = null,
    height: Dp = 56.dp,
    background: DrawScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val shade = colors.surface.copy(alpha = 0.7f)
    val total = totalMs.coerceAtLeast(1L)
    val from by rememberUpdatedState(fromMs)
    val to by rememberUpdatedState(toMs)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var grip by remember { mutableStateOf<RangeGrip?>(null) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = label
                stateDescription = "${clockTime(fromMs)} to ${clockTime(toMs)}"
            }
            .pointerInput(total, movable, minMs) {
                val reach = 28.dp.toPx()
                var startFrom = 0L
                var startTo = 0L
                var startX = 0f
                fun ms(dx: Float) = (dx / size.width * total).toLong()
                detectDragGestures(
                    onDragStart = { o ->
                        val xs = from.toFloat() / total * size.width
                        val xe = to.toFloat() / total * size.width
                        grip = when {
                            abs(o.x - xs) <= reach && abs(o.x - xs) <= abs(o.x - xe) -> RangeGrip.START
                            abs(o.x - xe) <= reach -> RangeGrip.END
                            movable && o.x in xs..xe -> RangeGrip.MOVE
                            abs(o.x - xs) < abs(o.x - xe) -> RangeGrip.START
                            else -> RangeGrip.END
                        }
                        startFrom = from
                        startTo = to
                        startX = o.x
                    },
                    onDrag = { c, _ ->
                        val d = ms(c.position.x - startX)
                        // A strip shorter than the shortest part: the whole of it, nothing to drag.
                        val min = minMs.coerceAtMost(total)
                        when (grip) {
                            RangeGrip.START -> change((startFrom + d).coerceIn(0L, (startTo - min).coerceAtLeast(0L)), startTo, RangeGrip.START)
                            RangeGrip.END -> change(startFrom, (startTo + d).coerceIn((startFrom + min).coerceAtMost(total), total), RangeGrip.END)
                            RangeGrip.MOVE -> {
                                val len = (startTo - startFrom).coerceIn(0L, total)
                                val s = (startFrom + d).coerceIn(0L, total - len)
                                change(s, s + len, RangeGrip.MOVE)
                            }
                            null -> Unit
                        }
                    },
                    onDragEnd = { grip = null; done() },
                    onDragCancel = { grip = null; done() },
                )
            },
    ) {
        val r = 6.dp.toPx()
        background()
        val xs = fromMs.toFloat() / total * size.width
        val xe = toMs.toFloat() / total * size.width
        // Outside the part: shaded.
        drawRect(shade, Offset.Zero, Size(xs, size.height))
        drawRect(shade, Offset(xe, 0f), Size(size.width - xe, size.height))
        // The part's frame and its two handles.
        val line = 3.dp.toPx()
        drawRect(accent, Offset(xs, 0f), Size(xe - xs, line))
        drawRect(accent, Offset(xs, size.height - line), Size(xe - xs, line))
        val hw = 12.dp.toPx()
        listOf(xs - hw, xe).forEachIndexed { i, x ->
            val active = grip == (if (i == 0) RangeGrip.START else RangeGrip.END) || grip == RangeGrip.MOVE
            drawRoundRect(accent, Offset(x, 0f), Size(hw, size.height), CornerRadius(r, r), alpha = if (active) 1f else 0.9f)
            drawRect(Color.White, Offset(x + hw / 2f - 1.dp.toPx(), size.height * 0.35f), Size(2.dp.toPx(), size.height * 0.3f))
        }
        markMs?.let { m ->
            val x = m.toFloat() / total * size.width
            drawRect(Color.White, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

/** A song's loudness as bars across the strip (for [RangeStrip]'s background). */
fun DrawScope.drawWaveform(peaks: FloatArray?, color: Color) {
    val p = peaks ?: return
    if (p.isEmpty()) return
    val bars = (size.width / 4.dp.toPx()).toInt().coerceAtLeast(10)
    val bw = size.width / bars
    for (i in 0 until bars) {
        val v = (i * p.size / bars until ((i + 1) * p.size / bars).coerceAtLeast(i * p.size / bars + 1)).maxOfOrNull { p[it.coerceAtMost(p.size - 1)] } ?: 0f
        val h = v.coerceIn(0.04f, 1f) * size.height * 0.9f
        drawRect(color, Offset(i * bw + bw * 0.2f, (size.height - h) / 2f), Size(bw * 0.6f, h))
    }
}

/** "1:05.3"-style time for a moment in a clip or a song. */
fun clockTime(ms: Long): String {
    val tenths = (ms.coerceAtLeast(0L) + 50L) / 100L
    val m = tenths / 600L
    val s = (tenths % 600L) / 10L
    val t = tenths % 10L
    return "$m:${s.toString().padStart(2, '0')}.$t"
}
