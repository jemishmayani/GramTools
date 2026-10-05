package com.insula.gramtools.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.Arrange
import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.ui.ColorPicker
import com.insula.gramtools.core.ui.GtIconButton
import kotlin.math.roundToInt
import com.insula.gramtools.core.ui.R as UiR

/**
 * Continuous edits from sliders and color drags: the first change opens a transaction and
 * the end of the drag commits it, so a whole drag is one undo step.
 */
class LiveEdit(private val store: EditorStore, private val label: String) {
    fun update(command: Command) {
        if (!store.isInTransaction) store.beginTransaction(label)
        store.update(command)
    }

    fun finish() {
        if (store.isInTransaction) store.commit()
    }
}

@Composable
fun PanelSurface(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
fun IconRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun AddPanel(onAdd: (ShapeType) -> Unit, onGallery: () -> Unit, onCamera: () -> Unit, onText: () -> Unit) = PanelSurface {
    IconRow {
        GtIconButton(UiR.drawable.gt_title, "Text", onText)
        GtIconButton(UiR.drawable.gt_add_photo_alternate, "Photos", onGallery)
        GtIconButton(UiR.drawable.gt_photo_camera, "Camera", onCamera)
        GtIconButton(UiR.drawable.gt_rectangle, "Rectangle", { onAdd(ShapeType.RECT) })
        GtIconButton(UiR.drawable.gt_circle, "Ellipse", { onAdd(ShapeType.ELLIPSE) })
    }
}

/** Solid fill color for the selected shapes. */
@Composable
fun FillPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val first = ids.firstNotNullOfOrNull { project.findNode(it) as? ShapeNode } ?: return@PanelSurface
    val current = (first.fill as? Fill.Solid)?.color?.argb ?: Color.Black.argb
    val live = LiveEdit(store, "Fill")
    ColorPicker(
        argb = current,
        onChange = { live.update(Edits.setFill(ids, Fill.Solid(Color(it)))) },
        onChangeFinished = live::finish,
        onPick = { store.dispatch("Fill", Edits.setFill(ids, Fill.Solid(Color(it)))) },
    )
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: (Float) -> String, onChange: (Float) -> Unit, onFinished: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        Slider(value, onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onFinished)
        Text(display(value), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(52.dp).padding(start = 8.dp))
    }
}

@Composable
fun CornerPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val shapes = ids.mapNotNull { project.findNode(it) as? ShapeNode }.filter { it.shape == ShapeType.RECT }
    val first = shapes.firstOrNull() ?: return@PanelSurface
    val max = shapes.minOf { minOf(it.size.width, it.size.height) } / 2f
    val live = LiveEdit(store, "Corner radius")
    SliderRow("Corners", first.cornerRadius.coerceAtMost(max), 0f..max.coerceAtLeast(1f), { "${it.roundToInt()}" },
        { live.update(Edits.setCornerRadius(shapes.map { s -> s.id }, it)) }, live::finish)
}

@Composable
fun OpacityPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val first = ids.firstNotNullOfOrNull { project.findNode(it) } ?: return@PanelSurface
    val live = LiveEdit(store, "Opacity")
    SliderRow("Opacity", first.opacity.value, 0f..1f, { "${(it * 100).roundToInt()}%" },
        { live.update(Edits.setOpacity(ids, it)) }, live::finish)
}

@Composable
fun ArrangePanel(onArrange: (Arrange) -> Unit) = PanelSurface {
    IconRow {
        GtIconButton(UiR.drawable.gt_flip_to_front, "Bring to front", { onArrange(Arrange.TO_FRONT) })
        GtIconButton(UiR.drawable.gt_arrow_upward, "Bring forward", { onArrange(Arrange.FORWARD) })
        GtIconButton(UiR.drawable.gt_arrow_downward, "Send backward", { onArrange(Arrange.BACKWARD) })
        GtIconButton(UiR.drawable.gt_flip_to_back, "Send to back", { onArrange(Arrange.TO_BACK) })
    }
}

private enum class BgMode(val label: String) { SOLID("Solid"), LINEAR("Linear"), RADIAL("Radial") }

/** Canvas background: solid, linear or radial gradient (two colors). */
@Composable
fun BackgroundPanel(project: Project, store: EditorStore, onPickImage: () -> Unit) = PanelSurface {
    val bg = project.background
    val mode = when (bg) {
        is Fill.LinearGradient -> BgMode.LINEAR
        is Fill.RadialGradient -> BgMode.RADIAL
        else -> BgMode.SOLID
    }
    val colors = when (bg) {
        is Fill.Solid -> listOf(bg.color, contrastFor(bg.color))
        is Fill.LinearGradient -> listOf(bg.stops.first().color, bg.stops.last().color)
        is Fill.RadialGradient -> listOf(bg.stops.first().color, bg.stops.last().color)
        is Fill.ImageFill -> listOf(Color.White, Color.Black)
    }
    val angle = (bg as? Fill.LinearGradient)?.angleDegrees ?: 90f
    var stop by rememberSaveable { mutableIntStateOf(0) }
    if (mode == BgMode.SOLID) stop = 0

    fun build(m: BgMode, c: List<Color>, a: Float): Fill {
        val stops = listOf(GradientStop(0f, c[0]), GradientStop(1f, c[1]))
        return when (m) {
            BgMode.SOLID -> Fill.Solid(c[0])
            BgMode.LINEAR -> Fill.LinearGradient(stops, a)
            BgMode.RADIAL -> Fill.RadialGradient(stops)
        }
    }
    val live = LiveEdit(store, "Background")

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BgMode.entries.forEach { m ->
            FilterChip(selected = m == mode && bg !is Fill.ImageFill, onClick = { store.dispatch("Background", Edits.setBackground(build(m, colors, angle))) }, label = { Text(m.label) })
        }
        FilterChip(selected = bg is Fill.ImageFill, onClick = onPickImage, label = { Text("Photo") })
    }
    if (bg is Fill.ImageFill) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = bg.fit == com.insula.gramtools.core.model.ImageFit.COVER, onClick = {
                store.dispatch("Background", Edits.setBackground(bg.copy(fit = com.insula.gramtools.core.model.ImageFit.COVER)))
            }, label = { Text("Fill") })
            FilterChip(selected = bg.fit == com.insula.gramtools.core.model.ImageFit.CONTAIN, onClick = {
                store.dispatch("Background", Edits.setBackground(bg.copy(fit = com.insula.gramtools.core.model.ImageFit.CONTAIN)))
            }, label = { Text("Fit") })
        }
        SliderRow("Blur", bg.blurRadius, 0f..120f, { "${it.roundToInt()}" }, { live.update(Edits.setBackground(bg.copy(blurRadius = it))) }, live::finish)
        return@PanelSurface
    }
    if (mode != BgMode.SOLID) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Start", "End").forEachIndexed { i, label ->
                FilterChip(selected = stop == i, onClick = { stop = i }, label = { Text(label) })
            }
        }
    }
    fun withColor(argb: Int) = colors.toMutableList().also { it[stop] = Color(argb) }
    ColorPicker(
        argb = colors[stop].argb,
        onChange = { live.update(Edits.setBackground(build(mode, withColor(it), angle))) },
        onChangeFinished = live::finish,
        onPick = { store.dispatch("Background", Edits.setBackground(build(mode, withColor(it), angle))) },
        modifier = Modifier.padding(top = 8.dp),
    )
    if (mode == BgMode.LINEAR) {
        SliderRow("Angle", angle, 0f..360f, { "${it.roundToInt()}°" },
            { live.update(Edits.setBackground(build(mode, colors, it))) }, live::finish)
    }
}

private fun contrastFor(c: Color): Color =
    if (c == Color.White) Color.fromHex("#FF1E3A8A") else Color.White


/** Align to the slide (one object) or to each other (several); distribute needs 3 or more. */
@Composable
fun AlignPanel(count: Int, onAlign: (com.insula.gramtools.core.editing.Alignment) -> Unit, onDistribute: (com.insula.gramtools.core.editing.Axis) -> Unit) = PanelSurface {
    Text(
        if (count == 1) "Align to slide" else "Align to selection",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    IconRow {
        GtIconButton(UiR.drawable.gt_align_horizontal_left, "Align left", { onAlign(com.insula.gramtools.core.editing.Alignment.LEFT) })
        GtIconButton(UiR.drawable.gt_align_horizontal_center, "Align centers horizontally", { onAlign(com.insula.gramtools.core.editing.Alignment.CENTER_H) })
        GtIconButton(UiR.drawable.gt_align_horizontal_right, "Align right", { onAlign(com.insula.gramtools.core.editing.Alignment.RIGHT) })
        GtIconButton(UiR.drawable.gt_align_vertical_top, "Align top", { onAlign(com.insula.gramtools.core.editing.Alignment.TOP) })
        GtIconButton(UiR.drawable.gt_align_vertical_center, "Align middles", { onAlign(com.insula.gramtools.core.editing.Alignment.CENTER_V) })
        GtIconButton(UiR.drawable.gt_align_vertical_bottom, "Align bottom", { onAlign(com.insula.gramtools.core.editing.Alignment.BOTTOM) })
        if (count >= 3) {
            GtIconButton(UiR.drawable.gt_horizontal_distribute, "Distribute horizontally", { onDistribute(com.insula.gramtools.core.editing.Axis.HORIZONTAL) })
            GtIconButton(UiR.drawable.gt_vertical_distribute, "Distribute vertically", { onDistribute(com.insula.gramtools.core.editing.Axis.VERTICAL) })
        }
    }
}

// --- Phase 2: image and effect panels ---

private fun Project.image(ids: List<String>) = ids.firstNotNullOfOrNull { findNode(it) as? com.insula.gramtools.core.model.ImageNode }

@Composable
fun MaskPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            com.insula.gramtools.core.model.MaskShape.RECT to "Rectangle",
            com.insula.gramtools.core.model.MaskShape.ELLIPSE to "Ellipse",
            com.insula.gramtools.core.model.MaskShape.ARCH to "Arch",
            com.insula.gramtools.core.model.MaskShape.HEXAGON to "Hexagon",
        ).forEach { (m, label) ->
            FilterChip(selected = img.mask == m, onClick = {
                store.dispatch("Mask", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(mask = m) })
            }, label = { Text(label) })
        }
    }
    if (img.mask == com.insula.gramtools.core.model.MaskShape.RECT) {
        val max = minOf(img.size.width, img.size.height) / 2f
        val live = LiveEdit(store, "Corner radius")
        SliderRow("Corners", img.cornerRadius.coerceAtMost(max), 0f..max.coerceAtLeast(1f), { "${it.roundToInt()}" },
            { r -> live.update(com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(cornerRadius = r) }) }, live::finish)
    }
}

@Composable
fun FlipPanel(ids: List<String>, store: EditorStore) = PanelSurface {
    IconRow {
        GtIconButton(UiR.drawable.gt_flip, "Flip horizontally", {
            store.dispatch("Flip", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(flipX = !it.flipX) })
        })
        GtIconButton(UiR.drawable.gt_swap_vert, "Flip vertically", {
            store.dispatch("Flip", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(flipY = !it.flipY) })
        })
    }
}

@Composable
fun AdjustPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val a = img.adjust
    val live = LiveEdit(store, "Adjust")
    fun set(change: (com.insula.gramtools.core.model.Adjustments) -> com.insula.gramtools.core.model.Adjustments) =
        live.update(com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(adjust = change(it.adjust)) })
    fun pct(v: Float) = "${(v * 100).roundToInt()}"
    SliderRow("Brightness", a.brightness, -1f..1f, ::pct, { v -> set { it.copy(brightness = v) } }, live::finish)
    SliderRow("Contrast", a.contrast, -1f..1f, ::pct, { v -> set { it.copy(contrast = v) } }, live::finish)
    SliderRow("Saturation", a.saturation, -1f..1f, ::pct, { v -> set { it.copy(saturation = v) } }, live::finish)
    SliderRow("Warmth", a.warmth, -1f..1f, ::pct, { v -> set { it.copy(warmth = v) } }, live::finish)
    SliderRow("Blur", a.blur, 0f..60f, { "${it.roundToInt()}" }, { v -> set { it.copy(blur = v) } }, live::finish)
    androidx.compose.material3.TextButton(onClick = {
        store.dispatch("Reset adjustments", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(adjust = com.insula.gramtools.core.model.Adjustments()) })
    }) { Text("Reset") }
}

private fun Project.borderOf(ids: List<String>) = ids.firstNotNullOfOrNull {
    when (val n = findNode(it)) {
        is com.insula.gramtools.core.model.ImageNode -> n.border ?: Unit
        is ShapeNode -> n.border ?: Unit
        is com.insula.gramtools.core.model.TextNode -> n.style.stroke ?: Unit
        else -> null
    }
} as? com.insula.gramtools.core.model.Border

private fun Project.shadowOf(ids: List<String>) = ids.firstNotNullOfOrNull {
    when (val n = findNode(it)) {
        is com.insula.gramtools.core.model.ImageNode -> n.shadow ?: Unit
        is ShapeNode -> n.shadow ?: Unit
        is com.insula.gramtools.core.model.TextNode -> n.style.shadow ?: Unit
        else -> null
    }
} as? com.insula.gramtools.core.model.Shadow

@Composable
fun BorderPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    // No on/off step: controls show a default border, and the first change creates it.
    val existing = project.borderOf(ids)
    val border = existing ?: DefaultBorder
    val live = LiveEdit(store, "Border")
    fun set(b: com.insula.gramtools.core.model.Border?) = com.insula.gramtools.core.editing.ImageEdits.setBorder(ids, b)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            com.insula.gramtools.core.model.BorderPosition.INSIDE to "Inside",
            com.insula.gramtools.core.model.BorderPosition.CENTER to "Center",
            com.insula.gramtools.core.model.BorderPosition.OUTSIDE to "Outside",
        ).forEach { (position, label) ->
            FilterChip(
                selected = existing != null && border.position == position,
                onClick = { store.dispatch("Border", set(border.copy(position = position))) },
                label = { Text(label) },
            )
        }
        Spacer(Modifier.weight(1f))
        if (existing != null) RemoveButton("Remove border") { store.dispatch("Border", set(null)) }
    }
    SliderRow("Width", border.width, 1f..60f, { "${it.roundToInt()}" }, { live.update(set(border.copy(width = it))) }, live::finish)
    ColorPicker(
        argb = border.color.argb,
        onChange = { live.update(set(border.copy(color = Color(it)))) },
        onChangeFinished = live::finish,
        onPick = { store.dispatch("Border", set(border.copy(color = Color(it)))) },
    )
}

@Composable
fun ShadowPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    // No on/off step: controls show a default shadow, and the first change creates it.
    val existing = project.shadowOf(ids)
    val shadow = existing ?: DefaultShadow
    val live = LiveEdit(store, "Shadow")
    fun set(s: com.insula.gramtools.core.model.Shadow?) = com.insula.gramtools.core.editing.ImageEdits.setShadow(ids, s)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (existing == null) "Move a slider or pick a color to add a shadow" else "Shadow",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (existing != null) RemoveButton("Remove shadow") { store.dispatch("Shadow", set(null)) }
    }
    SliderRow("Softness", shadow.blur, 0f..80f, { "${it.roundToInt()}" }, { live.update(set(shadow.copy(blur = it))) }, live::finish)
    SliderRow("Distance", shadow.offset.y, -60f..60f, { "${it.roundToInt()}" },
        { live.update(set(shadow.copy(offset = com.insula.gramtools.core.model.Vec2(shadow.offset.x, it)))) }, live::finish)
    ColorPicker(
        argb = shadow.color.argb,
        onChange = { live.update(set(shadow.copy(color = Color(it)))) },
        onChangeFinished = live::finish,
        onPick = { store.dispatch("Shadow", set(shadow.copy(color = Color(it)))) },
    )
}

private val DefaultBorder = com.insula.gramtools.core.model.Border(8f, Color.White)
private val DefaultShadow = com.insula.gramtools.core.model.Shadow(Color.fromHex("#66000000"))

@Composable
private fun RemoveButton(label: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(UiR.drawable.gt_delete), contentDescription = null,
            modifier = Modifier.size(18.dp).padding(end = 4.dp),
        )
        Text(label.substringBefore(' '))
    }
}

/** Crop mode: the frame stays put; drag to move the photo inside it, pinch to scale it. */
@Composable
fun CropPanel(
    node: com.insula.gramtools.core.model.ImageNode?,
    onTrim: (left: Float, top: Float, right: Float, bottom: Float) -> Unit,
    onAspect: (Float?) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) = PanelSurface {
    Text(
        "Drag the corners or edges to crop · drag inside to move the photo · pinch to zoom",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Original" to null, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "9:16" to 9f / 16f, "16:9" to 16f / 9f).forEach { (label, r) ->
            FilterChip(selected = false, onClick = { onAspect(r) }, label = { Text(label) })
        }
    }
    if (node != null) {
        // Exact trim, in percent of the photo, as seen in the frame.
        val c = com.insula.gramtools.core.editing.CropMath.shown(node.crop, node.flipX, node.flipY)
        val l = c.left * 100f
        val t = c.top * 100f
        val r = (1f - c.right) * 100f
        val b = (1f - c.bottom) * 100f
        Text("Trim (%)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            com.insula.gramtools.core.ui.NumberField("Left", l, { onTrim(it, t, r, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Top", t, { onTrim(l, it, r, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Right", r, { onTrim(l, t, it, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Bottom", b, { onTrim(l, t, r, it) }, Modifier.weight(1f), decimals = 1)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
        androidx.compose.material3.Button(onClick = onDone, modifier = Modifier.weight(1f)) { Text("Done") }
    }
}
