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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
        // Wide enough for "Smoothness" or "Roundness" on one line (they used to break mid-word).
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(LABEL_WIDTH))
        Slider(value, onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onFinished)
        // Tap the value to type an exact number, in the same units it is shown in (%, °, px, ×).
        EditableValue(label, display(value)) { typed ->
            onChange(fromDisplay(typed, range, display))
            onFinished()
        }
    }
}

/** Room for a slider's name. */
private val LABEL_WIDTH = 96.dp

/** First number in [s] ("72%", "-15°", "3.5×"), or null. */
internal fun numberIn(s: String): Float? = Regex("-?\\d+(?:[.,]\\d+)?").find(s)?.value?.replace(',', '.')?.toFloatOrNull()

/**
 * Turns a typed number back into the slider's own value, assuming the shown number changes in a
 * straight line across the range (true for %, degrees, pixels and multipliers). Kept in range.
 */
internal fun fromDisplay(typed: Float, range: ClosedFloatingPointRange<Float>, display: (Float) -> String): Float {
    val d0 = numberIn(display(range.start))
    val d1 = numberIn(display(range.endInclusive))
    val raw = if (d0 != null && d1 != null && d1 != d0) {
        range.start + (typed - d0) / (d1 - d0) * (range.endInclusive - range.start)
    } else typed
    return raw.coerceIn(range.start, range.endInclusive)
}

/** The value beside a slider, in a small box: tap it to type an exact number. */
@Composable
fun EditableValue(label: String, shown: String, onNumber: (Float) -> Unit) {
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    Text(
        shown,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier
            .padding(start = 8.dp)
            .width(56.dp)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClickLabel = "Type a value") { editing = true }
            .padding(vertical = 6.dp),
    )
    if (editing) {
        var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(numberIn(shown)?.let { if (it == it.roundToInt().toFloat()) "${it.roundToInt()}" else "$it" } ?: "") }
        fun commit() {
            text.replace(',', '.').toFloatOrNull()?.let(onNumber)
            editing = false
        }
        // The unit after the number ("%", "°", "×"), shown after what you type.
        val unit = shown.trimStart('-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', '.', ',').trim().takeIf { it.isNotEmpty() }
        val unitSuffix: (@Composable () -> Unit)? = unit?.let { u -> @Composable { Text(u) } }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(label) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter { it.isDigit() || it == '-' || it == '.' || it == ',' }.take(9) },
                    singleLine = true,
                    suffix = unitSuffix,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commit() }),
                )
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { commit() }) { Text("Set") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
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
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(LABEL_WIDTH))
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
        EditableValue(label, "${degrees.roundToInt()}°") { typed ->
            onChange(typed.coerceIn(range.start, range.endInclusive))
            onFinished()
        }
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
