package com.insula.gramtools.feature.editor

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.Knob
import com.insula.gramtools.core.ui.AngleRow
import com.insula.gramtools.core.ui.FillEditor
import com.insula.gramtools.core.ui.SliderRow

/**
 * Draws [knobs] for [current] (sliders, color editors, direction dials). [change] turns "change
 * the target with this function" into a command (e.g. on every selected layer); each drag is one
 * undo step named [label].
 */
@Composable
fun <T> KnobControls(knobs: List<Knob<T>>, current: T, store: EditorStore, label: String, change: ((T) -> T) -> Command) {
    val live = LiveEdit(store, label)
    knobs.forEach { k ->
        if (!k.showWhen(current)) return@forEach
        when (k) {
            is Knob.Slider -> SliderRow(
                k.label, k.get(current).coerceIn(k.range.start, k.range.endInclusive), k.range, k.display,
                { v -> live.update(change { t -> k.set(t, v) }) }, live::finish,
            )
            is Knob.Choice -> {
                Text(
                    k.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                com.insula.gramtools.core.ui.SegmentedToggle(
                    k.options, selected = k.get(current),
                    onSelect = { i -> store.dispatch(label, change { t -> k.set(t, i) }) },
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            is Knob.Angle -> AngleRow(k.label, k.get(current), { v -> live.update(change { t -> k.set(t, v) }) }, live::finish, default = k.default)
            is Knob.Paint -> {
                Text(
                    k.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                FillEditor(
                    fill = k.get(current),
                    onDrag = { f -> live.update(change { t -> k.set(t, f) }) },
                    onDragEnd = live::finish,
                    onSet = { f -> store.dispatch(label, change { t -> k.set(t, f) }) },
                )
            }
        }
    }
}
