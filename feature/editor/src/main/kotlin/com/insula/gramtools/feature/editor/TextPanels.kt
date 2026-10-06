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
fun TextHighlightPanel(project: Project, ids: List<String>, store: EditorStore, measure: TextHeight) = PanelSurface {
    val style = project.textStyleOf(ids) ?: return@PanelSurface
    val s = TextStyler(store, ids, measure, "Text highlight")
    val hl = style.highlight ?: TextHighlight(Color.fromHex("#FFFACC15"))
    RemoveRow("Line highlight", style.highlight != null) { s.set { it.copy(highlight = null) } }
    SliderRow("Padding", hl.padding, 0f..40f, { "${it.roundToInt()}" }, { v -> s.drag { it.copy(highlight = hl.copy(padding = v)) } }, s::finish)
    FillEditor(
        fill = hl.paint,
        onDrag = { f -> s.drag { it.copy(highlight = hl.withPaint(f)) } },
        onDragEnd = s::finish,
        onSet = { f -> s.set { it.copy(highlight = hl.withPaint(f)) } },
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
