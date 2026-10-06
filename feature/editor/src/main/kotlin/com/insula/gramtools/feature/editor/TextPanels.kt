package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.AngleRow
import com.insula.gramtools.core.ui.FillEditor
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
    FillEditor(
        fill = style.fill,
        onDrag = { f -> s.drag { it.copy(fill = f) } },
        onDragEnd = s::finish,
        onSet = { f -> s.set { it.copy(fill = f) } },
    )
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
    SliderRow("Lines", style.lineHeight, 0.6f..3f, { "%.2f".format(it) }, { v -> s.drag { it.copy(lineHeight = v) } }, s::finish, default = 1.2f)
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
    val outlinePositions = listOf(BorderPosition.CENTER, BorderPosition.OUTSIDE)
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Center", "Outside"),
        selected = style.stroke?.let { outlinePositions.indexOf(it.position) } ?: -1,
        onSelect = { i -> s.set { it.copy(stroke = stroke.copy(position = outlinePositions[i])) } },
    )
    SliderRow("Width", stroke.width, 1f..30f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(stroke = stroke.copy(width = v)) } }, s::finish)
    FillEditor(
        fill = stroke.paint,
        onDrag = { f -> s.drag { it.copy(stroke = stroke.withPaint(f)) } },
        onDragEnd = s::finish,
        onSet = { f -> s.set { it.copy(stroke = stroke.withPaint(f)) } },
    )
}

@Composable
fun TextShadowPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text shadow")
    val shadow = style.shadow ?: Shadow(Color.fromHex("#66000000"))
    RemoveRow("Shadow", style.shadow != null) { s.set { it.copy(shadow = null) } }
    SliderRow("Softness", shadow.blur, 0f..60f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(shadow = shadow.copy(blur = v)) } }, s::finish)
    val dist = kotlin.math.hypot(shadow.offset.x, shadow.offset.y)
    val angle = shadowAngle(shadow.offset)
    SliderRow("Distance", dist, 0f..60f, { "${it.roundToInt()}" },
        { v -> s.drag { it.copy(shadow = shadow.copy(offset = shadowOffset(v, angle))) } }, s::finish)
    AngleRow("Angle", angle, { a -> s.drag { it.copy(shadow = shadow.copy(offset = shadowOffset(maxOf(dist, 1f), a))) } }, s::finish, default = 90f)
    FillEditor(
        fill = shadow.paint,
        onDrag = { f -> s.drag { it.copy(shadow = shadow.withPaint(f)) } },
        onDragEnd = s::finish,
        onSet = { f -> s.set { it.copy(shadow = shadow.withPaint(f)) } },
    )
}

@Composable
fun TextBackgroundPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text background")
    val bg = style.background ?: TextBackground(Color.White)
    var eachSide by rememberSaveable { mutableStateOf(bg.paddingLeft != null) }
    RemoveRow("Background box", style.background != null) { s.set { it.copy(background = null) } }
    if (style.background != null) {
        // Fit the box to the text, or keep the box's own size (text wraps and centers inside).
        com.insula.gramtools.core.ui.SegmentedToggle(
            listOf("Fit to text", "Keep box size"),
            selected = if (style.background?.keepSize == true) 1 else 0,
            onSelect = { i -> store.dispatch("Text box size", TextEdits.setBoxSizeKept(ids, keep = i == 1, measure)) },
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !eachSide, onClick = {
            eachSide = false
            s.set { it.copy(background = bg.copy(paddingLeft = null, paddingTop = null, paddingRight = null, paddingBottom = null)) }
        }, label = { Text("All sides") })
        FilterChip(selected = eachSide, onClick = {
            eachSide = true
            s.set { it.copy(background = bg.copy(paddingLeft = bg.left, paddingTop = bg.top, paddingRight = bg.right, paddingBottom = bg.bottom)) }
        }, label = { Text("Each side") })
    }
    if (eachSide) {
        SliderRow("Left", bg.left, 0f..200f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(paddingLeft = v)) } }, s::finish)
        SliderRow("Right", bg.right, 0f..200f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(paddingRight = v)) } }, s::finish)
        SliderRow("Top", bg.top, 0f..200f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(paddingTop = v)) } }, s::finish)
        SliderRow("Bottom", bg.bottom, 0f..200f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(paddingBottom = v)) } }, s::finish)
    } else {
        SliderRow("Padding", bg.padding, 0f..200f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(padding = v)) } }, s::finish)
    }
    SliderRow("Corners", bg.cornerRadius, 0f..150f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(cornerRadius = v)) } }, s::finish)
    FillEditor(
        fill = bg.paint,
        onDrag = { f -> s.drag { it.copy(background = bg.withPaint(f)) } },
        onDragEnd = s::finish,
        onSet = { f -> s.set { it.copy(background = bg.withPaint(f)) } },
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

/**
 * Highlight: as many highlights as you like, each on exactly the words you choose (or the whole
 * text), with color, size, padding, shift, rounded corners, tilt, opacity and in front/behind.
 */
@Composable
fun HighlightPanel(project: Project, id: String, store: EditorStore) = PanelSurface {
    val node = project.findNode(id) as? TextNode ?: return@PanelSurface
    var field by remember(id) { mutableStateOf(TextFieldValue(node.text)) }
    if (field.text != node.text) field = TextFieldValue(node.text)
    var openId by rememberSaveable(id) { mutableStateOf(node.marks.lastOrNull()?.id) }
    val live = LiveEdit(store, "Highlight")
    val sel = field.selection
    val hasSelection = sel.min < sel.max
    fun update(markId: String, change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) =
        live.update(TextEdits.updateMark(id, markId, change))
    fun set(markId: String, change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) =
        store.dispatch("Highlight", TextEdits.updateMark(id, markId, change))
    fun add(start: Int, end: Int) {
        val mark = com.insula.gramtools.core.model.TextMark(start = start, end = end)
        store.dispatch("Highlight", TextEdits.addMark(id, mark))
        openId = mark.id
    }

    SelectableText(field) { field = it.copy(text = node.text) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Button(enabled = hasSelection, onClick = { add(sel.min, sel.max) }) { Text("Highlight selection") }
        androidx.compose.material3.OutlinedButton(onClick = { add(0, node.text.length) }) { Text("Whole text") }
    }
    if (node.marks.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            node.marks.forEach { m ->
                val words = node.text.substring(m.start.coerceIn(0, node.text.length), m.end.coerceIn(0, node.text.length))
                FilterChip(selected = openId == m.id, onClick = { openId = m.id }, label = { Text("\u201c${words.take(18)}\u201d", maxLines = 1) })
            }
        }
    }
    val mark = node.marks.firstOrNull { it.id == openId } ?: return@PanelSurface
    FillEditor(mark.fill, onDrag = { f -> update(mark.id) { it.copy(fill = f) } }, onDragEnd = live::finish, onSet = { f -> set(mark.id) { it.copy(fill = f) } })
    SliderRow("Height", mark.size, 0.1f..2f, { "${(it * 100).roundToInt()}%" }, { v -> update(mark.id) { it.copy(size = v) } }, live::finish, default = 1f)
    SliderRow("Corners", mark.cornerRadius, 0f..80f, { "${it.roundToInt()}" }, { v -> update(mark.id) { it.copy(cornerRadius = v) } }, live::finish, default = 6f)
    SliderRow("Pad L/R", mark.padX, 0f..80f, { "${it.roundToInt()}" }, { v -> update(mark.id) { it.copy(padX = v) } }, live::finish, default = 6f)
    SliderRow("Pad T/B", mark.padY, 0f..60f, { "${it.roundToInt()}" }, { v -> update(mark.id) { it.copy(padY = v) } }, live::finish)
    SliderRow("Shift X", mark.offsetX, -80f..80f, { "${it.roundToInt()}" }, { v -> update(mark.id) { it.copy(offsetX = v) } }, live::finish)
    SliderRow("Shift Y", mark.offsetY, -80f..80f, { "${it.roundToInt()}" }, { v -> update(mark.id) { it.copy(offsetY = v) } }, live::finish)
    AngleRow("Tilt", mark.angle, { v -> update(mark.id) { it.copy(angle = v) } }, live::finish, range = -30f..30f)
    SliderRow("Opacity", mark.opacity, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> update(mark.id) { it.copy(opacity = v) } }, live::finish, default = 1f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("In front of the words", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = mark.onTop, onCheckedChange = { on -> set(mark.id) { it.copy(onTop = on) } })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = hasSelection, onClick = { set(mark.id) { it.copy(start = sel.min, end = sel.max) } }) { Text("Move to selection") }
        TextButton(onClick = { store.dispatch("Highlight", TextEdits.removeMark(id, mark.id)); openId = node.marks.firstOrNull { it.id != mark.id }?.id }) { Text("Remove") }
    }
}

/**
 * Format: bold, italic, underline and strikethrough, in any combination, on the selected words
 * (or the whole text when nothing is selected). Underline and strike can get their own color and thickness.
 */
@Composable
fun FormatPanel(project: Project, id: String, store: EditorStore) = PanelSurface {
    val node = project.findNode(id) as? TextNode ?: return@PanelSurface
    var field by remember(id) { mutableStateOf(TextFieldValue(node.text)) }
    if (field.text != node.text) field = TextFieldValue(node.text)
    val sel = field.selection
    val (a, b) = if (sel.min < sel.max) sel.min to sel.max else 0 to node.text.length
    fun covered(test: (com.insula.gramtools.core.model.TextFormat) -> Boolean): Boolean =
        b > a && (a until b).all { i -> node.formats.any { f -> i >= f.start && i < f.end && test(f) } }
    SelectableText(field) { field = it.copy(text = node.text) }
    Text(
        if (sel.min < sel.max) "Applies to the selected words" else "Applies to the whole text (select words to format just them)",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    IconRow {
        listOf(
            Triple(TextEdits.FormatKind.BOLD, UiR.drawable.gt_format_bold, "Bold") to covered { it.bold },
            Triple(TextEdits.FormatKind.ITALIC, UiR.drawable.gt_format_italic, "Italic") to covered { it.italic },
            Triple(TextEdits.FormatKind.UNDERLINE, UiR.drawable.gt_format_underlined, "Underline") to covered { it.underline },
            Triple(TextEdits.FormatKind.STRIKE, UiR.drawable.gt_format_strikethrough, "Strike") to covered { it.strike },
        ).forEach { (spec, on) ->
            val (kind, icon, label) = spec
            GtToggleButton(icon, label, on) { store.dispatch(label, TextEdits.toggleFormat(id, a, b, kind)) }
        }
    }
    // Line color and thickness when the words are underlined or struck through.
    val lined = node.formats.firstOrNull { (it.underline || it.strike) && it.start < b && it.end > a } ?: return@PanelSurface
    val live = LiveEdit(store, "Line")
    Text("Line", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = lined.lineColor == null, onClick = { store.dispatch("Line", TextEdits.setFormatLine(id, a, b, null, lined.lineThickness)) }, label = { Text("Text color") })
        (com.insula.gramtools.core.ui.LocalBrandSwatches.current.map { (it.fill as? com.insula.gramtools.core.model.Fill.Solid)?.color }.filterNotNull() +
            listOf("#FF141418", "#FFFFFFFF", "#FFE11D48", "#FF2F6BFF", "#FFFACC15", "#FF22C55E").map { Color.fromHex(it) }).distinct().forEach { c ->
            androidx.compose.foundation.layout.Box(
                Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(c.argb))
                    .border(if (lined.lineColor == c) 3.dp else 1.dp, if (lined.lineColor == c) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
                    .clickable { store.dispatch("Line", TextEdits.setFormatLine(id, a, b, c, lined.lineThickness)) },
            )
        }
    }
    SliderRow("Thickness", lined.lineThickness, 0.3f..4f, { "%.1f×".format(it) },
        { v -> live.update(TextEdits.setFormatLine(id, a, b, lined.lineColor, v)) }, live::finish, default = 1f)
}

/** The layer's words, read-only, for picking which ones a tool applies to (long-press to select). */
@Composable
private fun SelectableText(value: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    Text("Long-press to select words", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(value = value, onValueChange = onChange, readOnly = true, maxLines = 4, modifier = Modifier.fillMaxWidth())
}
