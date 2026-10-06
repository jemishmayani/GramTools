package com.insula.gramtools.core.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * A labeled slider. Double-tap it to reset to [default] (or 0 / the range start when not given).
 * Every drag is one undo step via [onFinished].
 */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    default: Float? = null,
) {
    val reset = default ?: if (0f in range) 0f else range.start
    Row(
        Modifier.doubleTapToReset { onChange(reset); onFinished() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        Slider(value, onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onFinished)
        Text(display(value), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(52.dp).padding(start = 8.dp))
    }
}

/**
 * An angle: a dial (circle with a pointer, drag it round) next to a slider, the same everywhere
 * an angle is set. 0° points right, 90° down. Double-tap to reset.
 */
@Composable
fun AngleRow(
    label: String,
    degrees: Float,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    range: ClosedFloatingPointRange<Float> = 0f..360f,
    default: Float = 0f,
) {
    val accent = MaterialTheme.colorScheme.primary
    val ring = MaterialTheme.colorScheme.outlineVariant
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val finish by androidx.compose.runtime.rememberUpdatedState(onFinished)
    Row(Modifier.doubleTapToReset { onChange(default); onFinished() }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        androidx.compose.foundation.Canvas(
            Modifier.size(40.dp).pointerInput(range) {
                fun angleAt(p: androidx.compose.ui.geometry.Offset): Float {
                    var a = Math.toDegrees(kotlin.math.atan2((p.y - size.height / 2f).toDouble(), (p.x - size.width / 2f).toDouble())).toFloat()
                    if (range.start >= 0f) a = (a + 360f) % 360f
                    return a.coerceIn(range.start, range.endInclusive)
                }
                detectDragGestures(
                    onDragStart = { change(angleAt(it)) },
                    onDragEnd = { finish() },
                    onDragCancel = { finish() },
                ) { c, _ -> c.consume(); change(angleAt(c.position)) }
            },
        ) {
            val r = size.minDimension / 2f - 3.dp.toPx()
            val c = center
            drawCircle(ring, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            val rad = Math.toRadians(degrees.toDouble())
            val tip = androidx.compose.ui.geometry.Offset(c.x + (kotlin.math.cos(rad) * r).toFloat(), c.y + (kotlin.math.sin(rad) * r).toFloat())
            drawLine(accent, c, tip, 2.dp.toPx())
            drawCircle(accent, 4.dp.toPx(), tip)
            drawCircle(accent, 2.dp.toPx(), c)
        }
        Slider(degrees.coerceIn(range.start, range.endInclusive), onChange, Modifier.weight(1f).padding(start = 8.dp), valueRange = range, onValueChangeFinished = onFinished)
        Text("${degrees.roundToInt()}°", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(52.dp).padding(start = 8.dp))
    }
}

/** Calls [onReset] on a double tap anywhere in the element, without stealing its normal touches. */
fun Modifier.doubleTapToReset(onReset: () -> Unit): Modifier = composed {
    val reset by androidx.compose.runtime.rememberUpdatedState(onReset)
    val timeout = androidx.compose.ui.platform.LocalViewConfiguration.current.doubleTapTimeoutMillis
    var lastUp by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val up = waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial) ?: return@awaitEachGesture
            val still = (up.position - down.position).getDistance() < viewConfiguration.touchSlop
            if (still && up.uptimeMillis - lastUp < timeout) {
                lastUp = 0L
                reset()
            } else if (still) {
                lastUp = up.uptimeMillis
            }
        }
    }
}
