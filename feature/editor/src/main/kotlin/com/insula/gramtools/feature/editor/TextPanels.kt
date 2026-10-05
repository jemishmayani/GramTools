package com.insula.gramtools.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.TextEdits
import com.insula.gramtools.core.editing.TextHeight
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextHighlight
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.ui.ColorPicker
import com.insula.gramtools.core.ui.GtToggleButton
import kotlin.math.roundToInt
import com.insula.gramtools.core.ui.R as UiR

private fun Project.textStyleOf(ids: List<String>): TypeStyle? =
    ids.firstNotNullOfOrNull { findNode(it) as? TextNode }?.style

/** Style edits for the selected text layers: dispatch for taps, live (one undo step) for drags. */
private class TextStyler(private val store: EditorStore, private val ids: List<String>, private val measure: TextHeight, label: String) {
    private val live = LiveEdit(store, label)
    private val label = label
    fun set(change: (TypeStyle) -> TypeStyle) = store.dispatch(label, TextEdits.setStyle(ids, measure, change))
    fun drag(change: (TypeStyle) -> TypeStyle) = live.update(TextEdits.setStyle(ids, measure, change))
    fun finish() = live.finish()
}

/** Typing panel above the keyboard; the canvas updates live. One editing session = one undo step. */
@Composable
fun TextEditPanel(project: Project, id: String, onType: (String) -> Unit, onDone: () -> Unit) = PanelSurface {
    val node = project.findNode(id) as? TextNode ?: return@PanelSurface
    var value by remember(id) { mutableStateOf(TextFieldValue(node.text, TextRange(node.text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(id) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it; onType(it.text) },
            minLines = 1,
            maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        TextButton(onClick = onDone, modifier = Modifier.padding(start = 8.dp)) { Text("Done") }
    }
}

@Composable
fun TextSizePanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text size")
    SliderRow("Size", style.size, 8f..400f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(size = v) } }, s::finish)
}

@Composable
fun TextColorPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text color")
    val gradient = style.fill as? Fill.LinearGradient
    val colors = gradient?.let { listOf(it.stops.first().color, it.stops.last().color) }
        ?: listOf((style.fill as? Fill.Solid)?.color ?: Color.Black, Color.fromHex("#FF4F7CFF"))
    var stop by rememberSaveable { mutableIntStateOf(0) }
    if (gradient == null) stop = 0
    fun fillWith(c: List<Color>, angle: Float = gradient?.angleDegrees ?: 0f): Fill =
        if (gradient == null) Fill.Solid(c[0]) else Fill.LinearGradient(listOf(GradientStop(0f, c[0]), GradientStop(1f, c[1])), angle)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = gradient == null, onClick = { s.set { it.copy(fill = Fill.Solid(colors[0])) } }, label = { Text("Solid") })
        FilterChip(selected = gradient != null, onClick = {
            s.set { it.copy(fill = Fill.LinearGradient(listOf(GradientStop(0f, colors[0]), GradientStop(1f, colors[1])), 0f)) }
        }, label = { Text("Gradient") })
        if (gradient != null) {
            listOf("Start", "End").forEachIndexed { i, l -> FilterChip(selected = stop == i, onClick = { stop = i }, label = { Text(l) }) }
        }
    }
    fun with(argb: Int) = colors.toMutableList().also { it[stop] = Color(argb) }
    ColorPicker(
        argb = colors[stop].argb,
        onChange = { c -> s.drag { it.copy(fill = fillWith(with(c))) } },
        onChangeFinished = s::finish,
        onPick = { c -> s.set { it.copy(fill = fillWith(with(c))) } },
        modifier = Modifier.padding(top = 8.dp),
    )
    if (gradient != null) {
        SliderRow("Angle", gradient.angleDegrees, 0f..360f, { "${it.roundToInt()}°" },
            { a -> s.drag { it.copy(fill = fillWith(colors, a)) } }, s::finish)
    }
}

@Composable
fun TextAlignPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text align")
    IconRow {
        listOf(
            Triple(TextAlign.START, UiR.drawable.gt_format_align_left, "Left"),
            Triple(TextAlign.CENTER, UiR.drawable.gt_format_align_center, "Center"),
            Triple(TextAlign.END, UiR.drawable.gt_format_align_right, "Right"),
            Triple(TextAlign.JUSTIFY, UiR.drawable.gt_format_align_justify, "Justify"),
        ).forEach { (align, icon, label) ->
            GtToggleButton(icon, label, style.align == align) { s.set { it.copy(align = align) } }
        }
    }
}

@Composable
fun TextSpacingPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text spacing")
    SliderRow("Lines", style.lineHeight, 0.6f..3f, { "%.2f".format(it) }, { v -> s.drag { it.copy(lineHeight = v) } }, s::finish)
    SliderRow("Letters", style.letterSpacing, -0.1f..0.5f, { "%.2f".format(it) }, { v -> s.drag { it.copy(letterSpacing = v) } }, s::finish)
}

@Composable
private fun RemoveRow(title: String, present: Boolean, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (present) title else "Move a slider or pick a color to add",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (present) {
            TextButton(onClick = onRemove) {
                Icon(painterResource(UiR.drawable.gt_delete), contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 4.dp))
                Text("Remove")
            }
        }
    }
}

@Composable
fun TextOutlinePanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text outline")
    val stroke = style.stroke ?: Border(4f, Color.White, BorderPosition.OUTSIDE)
    RemoveRow("Outline", style.stroke != null) { s.set { it.copy(stroke = null) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(BorderPosition.CENTER to "Center", BorderPosition.OUTSIDE to "Outside").forEach { (pos, l) ->
            FilterChip(selected = style.stroke?.position == pos, onClick = { s.set { it.copy(stroke = stroke.copy(position = pos)) } }, label = { Text(l) })
        }
    }
    SliderRow("Width", stroke.width, 1f..30f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(stroke = stroke.copy(width = v)) } }, s::finish)
    ColorPicker(
        argb = stroke.color.argb,
        onChange = { c -> s.drag { it.copy(stroke = stroke.copy(color = Color(c))) } },
        onChangeFinished = s::finish,
        onPick = { c -> s.set { it.copy(stroke = stroke.copy(color = Color(c))) } },
    )
}

@Composable
fun TextShadowPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text shadow")
    val shadow = style.shadow ?: Shadow(Color.fromHex("#66000000"))
    RemoveRow("Shadow", style.shadow != null) { s.set { it.copy(shadow = null) } }
    SliderRow("Softness", shadow.blur, 0f..60f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(shadow = shadow.copy(blur = v)) } }, s::finish)
    SliderRow("Distance", shadow.offset.y, -40f..40f, { "${it.roundToInt()}" },
        { v -> s.drag { it.copy(shadow = shadow.copy(offset = Vec2(shadow.offset.x, v))) } }, s::finish)
    ColorPicker(
        argb = shadow.color.argb,
        onChange = { c -> s.drag { it.copy(shadow = shadow.copy(color = Color(c))) } },
        onChangeFinished = s::finish,
        onPick = { c -> s.set { it.copy(shadow = shadow.copy(color = Color(c))) } },
    )
}

@Composable
fun TextBackgroundPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text background")
    val bg = style.background ?: TextBackground(Color.White)
    RemoveRow("Background box", style.background != null) { s.set { it.copy(background = null) } }
    SliderRow("Padding", bg.padding, 0f..120f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(padding = v)) } }, s::finish)
    SliderRow("Corners", bg.cornerRadius, 0f..100f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(cornerRadius = v)) } }, s::finish)
    ColorPicker(
        argb = bg.color.argb,
        onChange = { c -> s.drag { it.copy(background = bg.copy(color = Color(c))) } },
        onChangeFinished = s::finish,
        onPick = { c -> s.set { it.copy(background = bg.copy(color = Color(c))) } },
    )
}

@Composable
fun TextHighlightPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text highlight")
    val hl = style.highlight ?: TextHighlight(Color.fromHex("#FFFACC15"))
    RemoveRow("Line highlight", style.highlight != null) { s.set { it.copy(highlight = null) } }
    SliderRow("Padding", hl.padding, 0f..40f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(highlight = hl.copy(padding = v)) } }, s::finish)
    ColorPicker(
        argb = hl.color.argb,
        onChange = { c -> s.drag { it.copy(highlight = hl.copy(color = Color(c))) } },
        onChangeFinished = s::finish,
        onPick = { c -> s.set { it.copy(highlight = hl.copy(color = Color(c))) } },
    )
}

@Composable
fun TextCurvePanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text curve")
    SliderRow("Curve", style.curve, -1f..1f, { "${(it * 100).roundToInt()}" }, { v -> s.drag { it.copy(curve = v) } }, s::finish)
    Text(
        "Curves single-line text. Drag to the right to arch upward, left to bend downward.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.padding(2.dp))
}
