package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.CollageEdits
import com.insula.gramtools.core.editing.CollageLayouts
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.CollageLayout
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.FillEditor
import com.insula.gramtools.core.ui.SliderRow
import kotlin.math.roundToInt

/**
 * Collage layouts: how many photos, then a picture of each arrangement. [current] is outlined.
 * Adding a collage and changing one use the same picker.
 */
@Composable
fun CollageLayoutPanel(current: CollageLayout?, onPick: (CollageLayout) -> Unit) = PanelSurface {
    var photos by rememberSaveable { mutableIntStateOf(current?.areas?.size?.coerceIn(2, 9) ?: 4) }
    Text("Photos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (2..9).forEach { n -> FilterChip(selected = photos == n, onClick = { photos = n }, label = { Text("$n") }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CollageLayouts.forPhotos(photos).forEach { choice ->
            LayoutTile(choice.layout, choice.name, selected = current?.id == choice.layout.id) { onPick(choice.layout) }
        }
    }
}

/** A small picture of [layout]: its cells as rounded blocks. */
@Composable
private fun LayoutTile(layout: CollageLayout, name: String, selected: Boolean, onClick: () -> Unit) {
    val cell = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.width(72.dp).clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClickLabel = name, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val gap = size.minDimension * 0.05f
            val xs = layout.xs
            val ys = layout.ys
            layout.areas.forEach { a ->
                val l = xs[a.col0] * size.width + if (a.col0 > 0) gap / 2f else 0f
                val r = xs[a.col1] * size.width - if (a.col1 < xs.lastIndex) gap / 2f else 0f
                val t = ys[a.row0] * size.height + if (a.row0 > 0) gap / 2f else 0f
                val b = ys[a.row1] * size.height - if (a.row1 < ys.lastIndex) gap / 2f else 0f
                drawRoundRect(cell, Offset(l, t), Size(r - l, b - t), CornerRadius(gap, gap))
            }
        }
        Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A collage's spacing between cells, margin around them, rounded corners and the background in the gaps. */
@Composable
fun CollageSpacingPanel(project: Project, id: String, store: EditorStore) = PanelSurface {
    val c = project.findNode(id) as? CollageNode ?: return@PanelSurface
    val live = LiveEdit(store, "Collage spacing")
    val side = minOf(c.size.width, c.size.height)
    SliderRow("Spacing", c.gap, 0f..(side / 8f), { "${it.roundToInt()}" }, { live.update(CollageEdits.setSpacing(id, gap = it)) }, live::finish, default = 0f)
    SliderRow("Margin", c.margin, 0f..(side / 6f), { "${it.roundToInt()}" }, { live.update(CollageEdits.setSpacing(id, margin = it)) }, live::finish, default = 0f)
    SliderRow("Corners", c.cornerRadius, 0f..(side / 8f), { "${it.roundToInt()}" }, { live.update(CollageEdits.setSpacing(id, corner = it)) }, live::finish, default = 0f)
    Text("Background (shows in the spacing and margin)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = c.background == null, onClick = { store.dispatch("Collage background", CollageEdits.setBackground(id, null)) }, label = { Text("None") })
        FilterChip(selected = c.background != null, onClick = {
            if (c.background == null) store.dispatch("Collage background", CollageEdits.setBackground(id, Fill.Solid(com.insula.gramtools.core.model.Color.White)))
        }, label = { Text("Color") })
    }
    c.background?.let { bg ->
        FillEditor(
            fill = bg,
            onDrag = { live.update(CollageEdits.setBackground(id, it)) },
            onDragEnd = live::finish,
            onSet = { store.dispatch("Collage background", CollageEdits.setBackground(id, it)) },
        )
    }
}
