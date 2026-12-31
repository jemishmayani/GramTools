package com.insula.gramtools.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/** Colors taken from the current design (photos and objects), shown first in every picker. */
val LocalColorSuggestions = androidx.compose.runtime.compositionLocalOf<List<Int>> { emptyList() }

/** Swatches offered in every color picker. */
val DefaultSwatches: List<Int> = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFF6B6B6B, 0xFFF4E1D2, 0xFFE11D48, 0xFFF97316, 0xFFFACC15,
    0xFF22C55E, 0xFF0F766E, 0xFF06B6D4, 0xFF4F7CFF, 0xFF1E3A8A, 0xFF7C3AED, 0xFFDB2777,
).map { it.toInt() }

/**
 * Hue/saturation/brightness picker with swatches and a hex field. While a finger drags, [onChange]
 * fires continuously; [onChangeFinished] marks the end of that drag so it can be one undo step.
 * Swatch taps and hex entry call [onPick] for a single, complete change.
 */
@Composable
fun ColorPicker(
    argb: Int,
    onChange: (Int) -> Unit,
    onChangeFinished: () -> Unit,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Black, white and grey have no hue of their own: the one that was there stays, so a finger that
    // passes through them comes back to the same color.
    val memory = remember { HueMemory() }
    val hsv = remember(argb) { memory.next(FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) }) }
    val alpha = argb ushr 24
    fun compose(h: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(alpha, floatArrayOf(h, s, v))

    val suggestions = LocalColorSuggestions.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("From your design", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                suggestions.forEach { c ->
                    Box(
                        Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(Color(c))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(7.dp))
                            .clickable { onPick(c or 0xFF000000.toInt()) } // a swatch is the full color; the opacity bar sets see-through
                            .swatchSemantics(c),
                    )
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DefaultSwatches.forEach { c ->
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                        .border(if ((c and 0xFFFFFF) == (argb and 0xFFFFFF)) 2.dp else 1.dp, if ((c and 0xFFFFFF) == (argb and 0xFFFFFF)) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { onPick(c or 0xFF000000.toInt()) } // a swatch is the full color; the opacity bar sets see-through
                        .swatchSemantics(c, selected = (c and 0xFFFFFF) == (argb and 0xFFFFFF)),
                )
            }
        }
        // Saturation (x) and brightness (y) for the current hue.
        Canvas(
            Modifier.fillMaxWidth().height(120.dp).clip(MaterialTheme.shapes.small)
                .dragInput(onChangeFinished) { p, w, h ->
                    memory.picked(hsv[0], (p.x / w).coerceIn(0f, 1f), 1f - (p.y / h).coerceIn(0f, 1f)).let { onChange(compose(it[0], it[1], it[2])) }
                },
        ) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0], 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val c = Offset(hsv[1] * size.width, (1f - hsv[2]) * size.height)
            drawCircle(Color.White, 9.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.4f), 10.dp.toPx(), c, style = Stroke(1.dp.toPx()))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(
                Modifier.weight(1f).height(28.dp).clip(MaterialTheme.shapes.small)
                    .dragInput(onChangeFinished) { p, w, _ ->
                        memory.picked((p.x / w).coerceIn(0f, 1f) * 360f, hsv[1].coerceAtLeast(0.05f), hsv[2].coerceAtLeast(0.05f)).let { onChange(compose(it[0], it[1], it[2])) }
                    },
            ) {
                drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }))
                val x = hsv[0] / 360f * size.width
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
            }
            HexField(argb, onPick, Modifier.width(118.dp))
        }
        // Opacity: transparent on the left to fully opaque on the right, over a checkerboard.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(
                Modifier.weight(1f).height(28.dp).clip(MaterialTheme.shapes.small)
                    .dragInput(onChangeFinished) { p, w, _ ->
                        val a = ((p.x / w).coerceIn(0f, 1f) * 255f).toInt()
                        onChange((a shl 24) or (argb and 0xFFFFFF))
                    },
            ) {
                val cell = 7.dp.toPx()
                var y = 0f
                var row = 0
                while (y < size.height) {
                    var x = if (row % 2 == 0) 0f else cell
                    while (x < size.width) {
                        drawRect(Color(0xFFDADADF), Offset(x, y), androidx.compose.ui.geometry.Size(cell, cell))
                        x += 2 * cell
                    }
                    y += cell
                    row++
                }
                val opaque = Color(argb or 0xFF000000.toInt())
                drawRect(Brush.horizontalGradient(listOf(opaque.copy(alpha = 0f), opaque)))
                val x = alpha / 255f * size.width
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
                drawLine(Color.Black.copy(alpha = 0.35f), Offset(x + 2.dp.toPx(), 0f), Offset(x + 2.dp.toPx(), size.height), 1.dp.toPx())
            }
            Text(
                "${(alpha * 100 / 255)}%",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(118.dp),
            )
        }
    }
}

/**
 * Keeps the hue and strength of a color while it's too dark, too light or too grey to say what they
 * are. [picked] notes what the finger chose; [next] gives each new color with what's missing filled in.
 */
internal class HueMemory {
    private var hue = 0f
    private var saturation = 0f

    fun picked(h: Float, s: Float, v: Float): FloatArray {
        hue = h
        saturation = s
        return floatArrayOf(h, s, v)
    }

    fun next(hsv: FloatArray): FloatArray {
        val (h, s, v) = hsv
        // Dark or pale colors only say their hue roughly: one that's as good as the same stays as it is.
        val apart = kotlin.math.abs(h - hue).let { minOf(it, 360f - it) }
        val near = apart * s * v * 255f / 60f < 2f
        if (v == 0f) return floatArrayOf(hue, saturation, 0f)
        if (!near) hue = h
        if (kotlin.math.abs(s - saturation) * v * 255f >= 2f) saturation = s
        return floatArrayOf(hue, saturation, v)
    }
}

@Composable
private fun HexField(argb: Int, onPick: (Int) -> Unit, modifier: Modifier) {
    fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)
    var text by remember(argb) { mutableStateOf(hex(argb)) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
            // A whole color is used straight away: closing the keyboard another way than Done would lose it.
            if (text.length == 6 && text != hex(argb)) onPick((argb and 0xFF000000.toInt()) or text.toInt(16))
        },
        prefix = { Text("#") },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            if (text.length == 6) onPick((argb and 0xFF000000.toInt()) or text.toInt(16)) else text = hex(argb)
        }),
        modifier = modifier,
    )
}

/**
 * Reports every touch position (tap or drag) inside the element, then [onEnd] when the finger lifts.
 * Callbacks are read through updated state, so a drag keeps working while the color recomposes.
 */
@Composable
private fun Modifier.dragInput(onEnd: () -> Unit, onPosition: (Offset, Float, Float) -> Unit): Modifier {
    val end by rememberUpdatedState(onEnd)
    val position by rememberUpdatedState(onPosition)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            position(down.position, size.width.toFloat(), size.height.toFloat())
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                position(change.position, size.width.toFloat(), size.height.toFloat())
            }
            end()
        }
    }
}
