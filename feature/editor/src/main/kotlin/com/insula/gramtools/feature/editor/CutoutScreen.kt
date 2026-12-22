package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.SegmentedToggle
import com.insula.gramtools.core.ui.R as UiR

/**
 * Remove background: the photo on its own; tapping something keeps all of it and the rest goes.
 * More taps add to it, or take parts away. What goes stays faintly visible, to tap it back.
 */
@Composable
internal fun CutoutScreen(state: EditorViewModel.Cutting, vm: EditorViewModel) = Dialog(
    onDismissRequest = vm::cancelCutout,
    properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
) {
    var taking by remember { mutableStateOf(0) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Remove background", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (state.working) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp))
                GtIconButton(UiR.drawable.gt_undo, "Undo the last tap", vm::undoCutoutTap, enabled = state.taps > 0 && !state.working)
            }
            Text(
                when {
                    state.photo == null -> "Opening the photo\u2026"
                    state.taps == 0 -> "Tap what you want to keep: a person, an animal or a thing."
                    state.nothingLeft -> "Nothing is kept now. Tap what you want to keep."
                    taking == 0 -> "Tap anything else you want to keep too."
                    else -> "Tap what should go."
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CutoutPhoto(state, Modifier.weight(1f).fillMaxWidth()) { x, y -> vm.tapCutout(x, y, keep = taking == 0) }
            SegmentedToggle(listOf("Keep", "Take away"), selected = taking, onSelect = { taking = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = vm::cancelCutout, modifier = Modifier.weight(1f)) { Text("Cancel") }
                PopButton(vm::finishCutout, Modifier.weight(1f), enabled = state.taps > 0 && !state.nothingLeft && !state.working) { Text("Done") }
            }
        }
    }
}

@Composable
private fun CutoutPhoto(state: EditorViewModel.Cutting, modifier: Modifier, onTap: (Float, Float) -> Unit) {
    val photo = state.photo
    val latest by rememberUpdatedState(state)
    val tapped by rememberUpdatedState(onTap)
    val light = MaterialTheme.colorScheme.surfaceContainerLowest
    val dark = MaterialTheme.colorScheme.surfaceContainerHighest
    val whole = remember(photo) { photo?.asImageBitmap() }
    val cut = remember(state.cut) { state.cut?.asImageBitmap() }

    fun place(size: Size): Rect {
        val p = latest.photo ?: return Rect.Zero
        val s = minOf(size.width / p.width, size.height / p.height)
        val w = p.width * s
        val h = p.height * s
        return Rect(Offset((size.width - w) / 2f, (size.height - h) / 2f), Size(w, h))
    }
    Canvas(
        modifier.semantics { contentDescription = "The photo. Tap what to keep." }.pointerInput(Unit) {
            detectTapGestures { o ->
                val r = place(Size(size.width.toFloat(), size.height.toFloat()))
                if (!latest.working && r.width > 0f && r.contains(o)) tapped((o.x - r.left) / r.width, (o.y - r.top) / r.height)
            }
        },
    ) {
        if (whole == null) return@Canvas
        val r = place(size)
        val at = IntOffset(r.left.toInt(), r.top.toInt())
        val to = IntSize(r.width.toInt(), r.height.toInt())
        if (cut == null) {
            drawImage(whole, dstOffset = at, dstSize = to)
            return@Canvas
        }
        // See-through parts over squares, as everywhere pictures are cut out; what went shows faintly.
        clipRect(r.left, r.top, r.right, r.bottom) {
            drawRect(light, r.topLeft, r.size)
            val s = 12.dp.toPx()
            var row = 0
            while (row * s < r.height) {
                var col = row % 2
                while (col * s < r.width) {
                    drawRect(dark, Offset(r.left + col * s, r.top + row * s), Size(s, s))
                    col += 2
                }
                row++
            }
        }
        drawImage(whole, dstOffset = at, dstSize = to, alpha = 0.18f)
        drawImage(cut, dstOffset = at, dstSize = to)
        latest.lastTap?.let { (x, y) ->
            val c = Offset(r.left + x * r.width, r.top + y * r.height)
            drawCircle(Pop.Butter, 6.dp.toPx(), c)
            drawCircle(Pop.Ink, 6.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        }
    }
}
