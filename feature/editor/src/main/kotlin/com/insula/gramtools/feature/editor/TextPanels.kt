package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.AngleRow
import com.insula.gramtools.core.ui.FillEditor
import com.insula.gramtools.core.ui.swatchSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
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
    val node = project.findNode(id) as? TextNode
    if (node == null) {
        // The text was removed (e.g. undone) while typing: end the typing session instead of showing nothing.
        LaunchedEffect(id) { onDone() }
        return@PanelSurface
    }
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
        androidx.compose.material3.OutlinedButton(onClick = onDone, modifier = Modifier.padding(start = 8.dp)) { Text("Done") }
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
            androidx.compose.material3.OutlinedButton(onClick = onRemove) {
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
    // The box's shape: a (rounded) rectangle or an oval. Its border and shadow have their own tools.
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Rectangle", "Oval"),
        selected = if (bg.ellipse) 1 else 0,
        onSelect = { i -> s.set { it.copy(background = bg.copy(ellipse = i == 1)) } },
        modifier = Modifier.padding(vertical = 6.dp),
    )
    if (!bg.ellipse) {
        SliderRow("Corners", bg.cornerRadius, 0f..150f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(background = bg.copy(cornerRadius = v)) } }, s::finish)
    }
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
 * The text itself, to select words the usual way: long-press a word, then drag the handles (works
 * for a long essay as well as a title). Highlights and formatting already applied show in it.
 * Nothing selected means "the whole text" or "all", as each tool explains.
 */
@Composable
private fun TextSelector(
    text: String,
    selection: TextRange,
    onSelection: (TextRange) -> Unit,
    /** What [decorate] depends on (e.g. the highlights): the styled text is rebuilt only when it changes. */
    decorationKey: Any?,
    decorate: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (selection.collapsed) "Long-press and drag to select words" else "${selection.length} characters selected",
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onSelection(TextRange(0, text.length)) }) { Text("Select all") }
        TextButton(enabled = !selection.collapsed, onClick = { onSelection(TextRange(selection.max)) }) { Text("Deselect") }
    }
    // Built once per text and decoration, not on every slider frame (keeps panels light while dragging).
    val transform = remember(text, decorationKey) {
        val shown = androidx.compose.ui.text.buildAnnotatedString { append(text); decorate() }
        androidx.compose.ui.text.input.VisualTransformation {
            androidx.compose.ui.text.input.TransformedText(shown, androidx.compose.ui.text.input.OffsetMapping.Identity)
        }
    }
    val fieldValue = remember(text, selection) {
        TextFieldValue(text, TextRange(selection.start.coerceIn(0, text.length), selection.end.coerceIn(0, text.length)))
    }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    androidx.compose.foundation.text.BasicTextField(
        value = fieldValue,
        onValueChange = { v -> if (v.text == text) onSelection(v.selection) },
        readOnly = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        visualTransformation = transform,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 150.dp)
            .clip(shape)
            .background(colors.surfaceContainerLow)
            .border(1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/** A light background in [fill]'s main color, to show a highlight inside the selector. */
private fun markTint(fill: Fill): androidx.compose.ui.graphics.Color {
    val c = when (fill) {
        is Fill.Solid -> fill.color
        is Fill.LinearGradient -> fill.stops.first().color
        is Fill.RadialGradient -> fill.stops.first().color
        is Fill.SweepGradient -> fill.stops.first().color
        else -> Color.fromHex("#FFFACC15")
    }
    return androidx.compose.ui.graphics.Color(c.argb).copy(alpha = 0.45f)
}

/**
 * Highlight: as many highlights as you like, each on the words you pick (or the whole text),
 * with color, height, rounded corners, padding, shift, tilt, opacity and in front/behind.
 */
@Composable
fun HighlightPanel(project: Project, id: String, store: EditorStore) = PanelSurface {
    val node = project.findNode(id) as? TextNode ?: return@PanelSurface
    var selection by remember(id) { mutableStateOf(TextRange.Zero) }
    val sel = if (selection.collapsed) null else selection.min.coerceIn(0, node.text.length) to selection.max.coerceIn(0, node.text.length)
    fun overlaps(m: com.insula.gramtools.core.model.TextMark, r: Pair<Int, Int>) = m.start < r.second && m.end > r.first
    // What the settings change: the highlights in the selection, or every highlight when nothing is selected.
    val targets = if (sel == null) node.marks else node.marks.filter { overlaps(it, sel) }
    // Changing a setting on selected words that have no highlight yet highlights them with it.
    val newMarkId = remember(sel) { com.insula.gramtools.core.model.newId() }
    val live = LiveEdit(store, "Highlight")
    fun each(change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) =
        com.insula.gramtools.core.editing.Command { p ->
            val n = p.findNode(id) as? TextNode ?: return@Command p
            val now = if (sel == null) n.marks else n.marks.filter { overlaps(it, sel) }
            if (now.isEmpty() && sel != null) {
                TextEdits.addMark(id, change(com.insula.gramtools.core.model.TextMark(id = newMarkId, start = sel.first, end = sel.second))).apply(p)
            } else {
                now.fold(p) { acc, m -> TextEdits.updateMark(id, m.id, change).apply(acc) }
            }
        }
    fun update(change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) = live.update(each(change))
    fun set(change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) = store.dispatch("Highlight", each(change))

    // Clear all: removes every highlight from this text in one step.
    if (node.marks.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${node.marks.size} highlight${if (node.marks.size == 1) "" else "s"}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.OutlinedButton(onClick = {
                store.dispatch("Clear highlights", com.insula.gramtools.core.editing.Command { p ->
                    node.marks.fold(p) { acc, m -> TextEdits.removeMark(id, m.id).apply(acc) }
                })
            }) { Text("Clear all highlights") }
        }
    }
    // Only where and in what color: dragging Height or Tilt doesn't rebuild the text box.
    TextSelector(node.text, selection, { selection = it }, decorationKey = node.marks.map { Triple(it.start, it.end, it.fill) }) {
        node.marks.forEach { m ->
            val a = m.start.coerceIn(0, node.text.length)
            val b = m.end.coerceIn(a, node.text.length)
            addStyle(androidx.compose.ui.text.SpanStyle(background = markTint(m.fill)), a, b)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        if (sel != null) {
            androidx.compose.material3.Button(enabled = targets.isEmpty(), onClick = {
                store.dispatch("Highlight", TextEdits.addMark(id, com.insula.gramtools.core.model.TextMark(id = newMarkId, start = sel.first, end = sel.second)))
            }) { Text("Highlight selection") }
            androidx.compose.material3.OutlinedButton(enabled = targets.isNotEmpty(), onClick = {
                // Takes the highlight off just the selected part, keeping it on the rest of those words.
                store.dispatch("Remove highlight", com.insula.gramtools.core.editing.Command { p ->
                    targets.fold(p) { acc, m ->
                        val pieces = listOfNotNull(
                            m.copy(id = com.insula.gramtools.core.model.newId(), end = sel.first).takeIf { it.end > it.start },
                            m.copy(id = com.insula.gramtools.core.model.newId(), start = sel.second).takeIf { it.end > it.start },
                        )
                        pieces.fold(TextEdits.removeMark(id, m.id).apply(acc)) { q, piece -> TextEdits.addMark(id, piece).apply(q) }
                    }
                })
            }) { Text("Remove from selection") }
        } else {
            androidx.compose.material3.OutlinedButton(onClick = {
                store.dispatch("Highlight", TextEdits.addMark(id, com.insula.gramtools.core.model.TextMark(start = 0, end = node.text.length)))
            }) { Text("Highlight whole text") }
        }
    }
    if (sel == null && node.marks.isEmpty()) return@PanelSurface
    Text(
        when {
            sel == null -> "Changing all ${node.marks.size} highlight${if (node.marks.size == 1) "" else "s"} (select words to change only those)"
            targets.isEmpty() -> "Pick a color or move a slider to highlight the selected words"
            else -> "Changing the highlight on the selected words"
        },
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
    val mark = targets.firstOrNull() ?: com.insula.gramtools.core.model.TextMark(start = 0, end = 0)
    FillEditor(mark.fill, onDrag = { f -> update { it.copy(fill = f) } }, onDragEnd = live::finish, onSet = { f -> set { it.copy(fill = f) } })
    SliderRow("Height", mark.size, 0.1f..2f, { "${(it * 100).roundToInt()}%" }, { v -> update { it.copy(size = v) } }, live::finish, default = 1f)
    SliderRow("Corners", mark.cornerRadius, 0f..80f, { "${it.roundToInt()}" }, { v -> update { it.copy(cornerRadius = v) } }, live::finish, default = 6f)
    SliderRow("Pad L/R", mark.padX, 0f..80f, { "${it.roundToInt()}" }, { v -> update { it.copy(padX = v) } }, live::finish, default = 6f)
    SliderRow("Pad T/B", mark.padY, 0f..60f, { "${it.roundToInt()}" }, { v -> update { it.copy(padY = v) } }, live::finish)
    SliderRow("Shift X", mark.offsetX, -80f..80f, { "${it.roundToInt()}" }, { v -> update { it.copy(offsetX = v) } }, live::finish)
    SliderRow("Shift Y", mark.offsetY, -80f..80f, { "${it.roundToInt()}" }, { v -> update { it.copy(offsetY = v) } }, live::finish)
    AngleRow("Tilt", mark.angle, { v -> update { it.copy(angle = v) } }, live::finish, range = -30f..30f)
    SliderRow("Opacity", mark.opacity, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> update { it.copy(opacity = v) } }, live::finish, default = 1f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("In front of the words", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = mark.onTop, onCheckedChange = { on -> set { it.copy(onTop = on) } })
    }
}

/**
 * Format: bold, italic, underline and strikethrough, in any combination, on the words you pick
 * (or the whole text when none are picked). Underline and strike each have their own color,
 * thickness and position.
 */
@Composable
fun FormatPanel(project: Project, id: String, store: EditorStore) = PanelSurface {
    val node = project.findNode(id) as? TextNode ?: return@PanelSurface
    var selection by remember(id) { mutableStateOf(TextRange.Zero) }
    val picked = !selection.collapsed
    val ranges = if (picked) listOf(selection.min.coerceIn(0, node.text.length) to selection.max.coerceIn(0, node.text.length)) else listOf(0 to node.text.length)
    val chars = ranges.flatMap { (a, b) -> (a until b).toList() }.filter { !node.text[it].isWhitespace() }
    fun formatAt(i: Int) = node.formats.lastOrNull { i >= it.start && i < it.end }
    fun all(test: (com.insula.gramtools.core.model.TextFormat) -> Boolean) = chars.isNotEmpty() && chars.all { formatAt(it)?.let(test) == true }
    val live = LiveEdit(store, "Format")

    TextSelector(node.text, selection, { selection = it }, decorationKey = node.formats) {
        node.formats.filter { !it.isPlain }.forEach { f ->
            val a = f.start.coerceIn(0, node.text.length)
            val b = f.end.coerceIn(a, node.text.length)
            addStyle(
                androidx.compose.ui.text.SpanStyle(
                    fontWeight = if (f.bold) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    fontStyle = if (f.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.combine(listOfNotNull(
                        androidx.compose.ui.text.style.TextDecoration.Underline.takeIf { f.underline },
                        androidx.compose.ui.text.style.TextDecoration.LineThrough.takeIf { f.strike },
                    )),
                ),
                a, b,
            )
        }
    }
    // What's already formatted: tap to select those words again.
    val parts = node.formats.filter { !it.isPlain }
    if (parts.isNotEmpty()) {
        Text("Formatted parts", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            parts.forEach { f ->
                val w = node.text.substring(f.start.coerceIn(0, node.text.length), f.end.coerceIn(0, node.text.length)).trim()
                val tags = listOfNotNull("B".takeIf { f.bold }, "I".takeIf { f.italic }, "U".takeIf { f.underline }, "S".takeIf { f.strike }).joinToString(" ")
                androidx.compose.material3.AssistChip(
                    onClick = { selection = TextRange(f.start.coerceIn(0, node.text.length), f.end.coerceIn(0, node.text.length)) },
                    label = { Text("\u201c${w.take(14)}\u201d \u00b7 $tags", maxLines = 1) },
                )
            }
        }
    }
    Text(
        if (!picked) "Applies to the whole text" else "Applies to the selected words",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    IconRow {
        listOf(
            Triple(TextEdits.FormatKind.BOLD, UiR.drawable.gt_format_bold, "Bold") to all { it.bold },
            Triple(TextEdits.FormatKind.ITALIC, UiR.drawable.gt_format_italic, "Italic") to all { it.italic },
            Triple(TextEdits.FormatKind.UNDERLINE, UiR.drawable.gt_format_underlined, "Underline") to all { it.underline },
            Triple(TextEdits.FormatKind.STRIKE, UiR.drawable.gt_format_strikethrough, "Strike") to all { it.strike },
        ).forEach { (spec, on) ->
            val (kind, icon, label) = spec
            GtToggleButton(icon, label, on) { store.dispatch(label, TextEdits.toggleFormat(id, ranges, kind)) }
        }
    }
    // Reset: bold, italic, underline and strike (and their line settings) off for the picked words or the whole text.
    androidx.compose.material3.OutlinedButton(
        enabled = chars.any { formatAt(it)?.isPlain == false },
        onClick = {
            store.dispatch("Clear formatting", TextEdits.restyleFormat(id, ranges) { com.insula.gramtools.core.model.TextFormat(id = "", start = 0, end = 0) })
        },
        modifier = Modifier.padding(top = 4.dp),
    ) { Text(if (!picked) "Clear all formatting" else "Clear formatting of selection") }
    val sample = chars.mapNotNull { formatAt(it) }
    sample.firstOrNull { it.underline }?.let { u ->
        LineSettings(
            title = "Underline",
            color = u.underlineColor, thickness = u.underlineThickness, position = u.underlineOffset, positionRange = 0f..4f, positionDefault = 1f,
            onColor = { c -> store.dispatch("Underline", TextEdits.restyleFormat(id, ranges) { it.copy(underlineColor = c) }) },
            onThickness = { v -> live.update(TextEdits.restyleFormat(id, ranges) { it.copy(underlineThickness = v) }) },
            onPosition = { v -> live.update(TextEdits.restyleFormat(id, ranges) { it.copy(underlineOffset = v) }) },
            onFinished = live::finish,
        )
    }
    sample.firstOrNull { it.strike }?.let { st ->
        LineSettings(
            title = "Strike",
            color = st.strikeColor, thickness = st.strikeThickness, position = st.strikeOffset, positionRange = -1f..1f, positionDefault = 0f,
            onColor = { c -> store.dispatch("Strike", TextEdits.restyleFormat(id, ranges) { it.copy(strikeColor = c) }) },
            onThickness = { v -> live.update(TextEdits.restyleFormat(id, ranges) { it.copy(strikeThickness = v) }) },
            onPosition = { v -> live.update(TextEdits.restyleFormat(id, ranges) { it.copy(strikeOffset = v) }) },
            onFinished = live::finish,
        )
    }
}

/** Color, thickness and position of an underline or strike line. */
@Composable
private fun LineSettings(
    title: String,
    color: Color?,
    thickness: Float,
    position: Float,
    positionRange: ClosedFloatingPointRange<Float>,
    positionDefault: Float,
    onColor: (Color?) -> Unit,
    onThickness: (Float) -> Unit,
    onPosition: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = color == null, onClick = { onColor(null) }, label = { Text("Text color") })
        (com.insula.gramtools.core.ui.LocalBrandSwatches.current.mapNotNull { (it.fill as? com.insula.gramtools.core.model.Fill.Solid)?.color } +
            listOf("#FF141418", "#FFFFFFFF", "#FFE11D48", "#FF2F6BFF", "#FFFACC15", "#FF22C55E").map { Color.fromHex(it) }).distinct().forEach { c ->
            androidx.compose.foundation.layout.Box(
                Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(c.argb))
                    .border(if (color == c) 3.dp else 1.dp, if (color == c) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
                    .clickable { onColor(c) }
                    .swatchSemantics(c.argb, selected = color == c),
            )
        }
    }
    SliderRow("Thickness", thickness, 0.3f..4f, { "%.1f\u00d7".format(it) }, onThickness, onFinished, default = 1f)
    SliderRow("Position", position, positionRange, { "%.1f".format(it) }, onPosition, onFinished, default = positionDefault)
}
