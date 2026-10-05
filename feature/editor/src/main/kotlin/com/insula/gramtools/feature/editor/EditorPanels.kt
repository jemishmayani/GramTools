package com.insula.gramtools.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) { content() }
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
fun AddPanel(onAdd: (ShapeType) -> Unit, onGallery: () -> Unit, onCamera: () -> Unit) = PanelSurface {
    IconRow {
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
fun BackgroundPanel(project: Project, store: EditorStore) = PanelSurface {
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
            FilterChip(selected = m == mode, onClick = { store.dispatch("Background", Edits.setBackground(build(m, colors, angle))) }, label = { Text(m.label) })
        }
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
