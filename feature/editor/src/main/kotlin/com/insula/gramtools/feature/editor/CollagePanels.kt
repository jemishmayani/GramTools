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
import androidx.compose.ui.graphics.drawscope.rotate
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
fun CollageLayoutPanel(
    current: CollageLayout?,
    /** Layouts ranked for the collage's own photos, best first. */
    suggested: List<com.insula.gramtools.core.editing.CollageLayoutChoice> = emptyList(),
    onPick: (CollageLayout) -> Unit,
) = PanelSurface {
    if (suggested.isNotEmpty()) {
        Text("Best for your photos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            suggested.forEach { choice -> LayoutTile(choice.layout, choice.name, selected = current?.id == choice.layout.id) { onPick(choice.layout) } }
        }
    }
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
        // Wide layouts (across slides) keep their proportions.
        val wide = layout.id.startsWith("seamless-")
        Canvas(Modifier.size(width = if (wide) 64.dp else 56.dp, height = if (wide) 32.dp else 56.dp)) {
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

/**
 * Collage styles: tiles showing each style; the applied style's own settings below (Polaroid
 * scatter: scatter, frame, spacing; Seamless: none). "All settings" opens spacing, margin, corners
 * and background in full.
 */
@Composable
fun CollageStylePanel(
    project: Project,
    id: String,
    store: EditorStore,
    /** The slide's colors: style backgrounds take a tint of them. */
    theme: List<com.insula.gramtools.core.model.Color> = emptyList(),
) = PanelSurface {
    val c = project.findNode(id) as? CollageNode ?: return@PanelSurface
    val style = com.insula.gramtools.core.editing.CollageStyles.byId(c.style)
    var all by rememberSaveable(c.style) { androidx.compose.runtime.mutableStateOf(style == null) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        com.insula.gramtools.core.editing.CollageStyles.all.forEach { st ->
            StyleTile(st.id, st.name, selected = st.id == c.style) {
                store.dispatch("Collage style", com.insula.gramtools.core.editing.CollageStyles.apply(id, st, theme))
            }
        }
    }
    if (style != null && !all) {
        if (style.knobs.isEmpty()) {
            Text("${style.name}: photos meet edge to edge, nothing to adjust.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        } else {
            Text("${style.name} settings", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            KnobControls(style.knobs, c, store, "Collage style") { change -> com.insula.gramtools.core.editing.CollageStyles.change(id, change) }
        }
        androidx.compose.material3.TextButton(onClick = { all = true }) { Text("All settings") }
        return@PanelSurface
    }
    CollageSpacingControls(c, id, store)
    if (style != null) androidx.compose.material3.TextButton(onClick = { all = false }) { Text("Fewer settings") }
}

/** A tiny picture of a collage style: four cells in its spacing, corners, frame and colors. */
@Composable
private fun StyleTile(id: String, name: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val cellColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    Column(
        Modifier.width(76.dp).clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClickLabel = name, onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val s = size.minDimension
            val spec = TileSpecs[id] ?: TileSpec(0xFFFFFFFF, 0.04f, 0f, 0f)
            val gap = spec.gap * s
            val margin = spec.margin * s
            val corner = spec.corner * s
            drawRect(androidx.compose.ui.graphics.Color(spec.background), Offset.Zero, size)
            val cellW = (s - 2 * margin - gap) / 2f
            for (r in 0..1) for (col in 0..1) {
                val l = margin + col * (cellW + gap)
                val t = margin + r * (cellW + gap)
                val rad = minOf(corner, cellW / 2f)
                val tiltDeg = if (id == "polaroid") listOf(-6f, 4f, 3f, -5f)[r * 2 + col] else 0f
                rotate(tiltDeg, Offset(l + cellW / 2f, t + cellW / 2f)) {
                    when (id) {
                        "gallery", "polaroid" -> {
                            drawRect(androidx.compose.ui.graphics.Color.White, Offset(l, t), Size(cellW, cellW))
                            val inset = cellW * 0.14f
                            drawRect(cellColor, Offset(l + inset, t + inset), Size(cellW - 2 * inset, cellW - 2 * inset))
                        }
                        "outline" -> drawRect(androidx.compose.ui.graphics.Color.Black, Offset(l, t), Size(cellW, cellW), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.025f))
                        else -> drawRoundRect(cellColor, Offset(l, t), Size(cellW, cellW), CornerRadius(rad, rad))
                    }
                }
            }
        }
        Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

/** How a style tile is drawn: background (ARGB) and spacing, margin and corners as fractions of the tile. */
private class TileSpec(val background: Long, val gap: Float, val margin: Float, val corner: Float)

private val TileSpecs = mapOf(
    "seamless" to TileSpec(0x00000000, 0f, 0f, 0f),
    "rounded" to TileSpec(0xFFFFFFFF, 0.06f, 0.06f, 0.12f),
    "floating" to TileSpec(0xFFF1F1F3, 0.1f, 0.1f, 0.08f),
    "gallery" to TileSpec(0xFFEEE9E2, 0.12f, 0.14f, 0f),
    "polaroid" to TileSpec(0xFFCDB79A, 0.12f, 0.14f, 0f),
    "film" to TileSpec(0xFF111111, 0.06f, 0.1f, 0.02f),
    "outline" to TileSpec(0x00000000, 0.07f, 0.07f, 0f),
    "bubbles" to TileSpec(0xFFFFFFFF, 0.08f, 0.08f, 1f),
    "backdrop" to TileSpec(0xFF9FA8C8, 0.09f, 0.14f, 0.06f),
    "magazine" to TileSpec(0xFFFFFFFF, 0.02f, 0f, 0f),
)

/** Spacing, margin, corners and background, in full. */
@Composable
private fun CollageSpacingControls(c: CollageNode, id: String, store: EditorStore) {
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
    (c.background as? Fill.ImageFill)?.let { photo ->
        SliderRow("Backdrop blur", photo.blurRadius, 0f..120f, { "${it.roundToInt()}" },
            { live.update(CollageEdits.setBackground(id, photo.copy(blurRadius = it))) }, live::finish)
        return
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

/**
 * A collage photo in its frame: zoom, nudge, centre or reset it. Dragging and pinching the photo on
 * the canvas do the same; this is the exact way.
 */
@Composable
fun CellPhotoPanel(project: Project, id: String, store: EditorStore, onReset: () -> Unit) = PanelSurface {
    val node = project.findNode(id) as? com.insula.gramtools.core.model.ImageNode ?: return@PanelSurface
    val asset = project.assets[node.assetId] ?: return@PanelSurface
    val cover = com.insula.gramtools.core.editing.CropMath.cover(asset.width, asset.height, node.size.width, node.size.height)
    val zoom = (cover.width / node.crop.width).coerceIn(1f, MAX_CELL_ZOOM)
    val live = LiveEdit(store, "Zoom photo")
    Text(
        "Drag the photo on the canvas to move it in its frame and pinch to zoom, or use these.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
    SliderRow(
        "Zoom", zoom, 1f..MAX_CELL_ZOOM, { "${(it * 100).roundToInt()}%" },
        { z ->
            live.update(com.insula.gramtools.core.editing.ImageEdits.update(listOf(id)) { n ->
                val now = cover.width / n.crop.width
                n.copy(crop = com.insula.gramtools.core.editing.CropMath.zoom(n.crop, z / now))
            })
        },
        live::finish, default = 1f,
    )
    fun nudge(dx: Float, dy: Float) = store.dispatch(
        "Nudge photo",
        com.insula.gramtools.core.editing.ImageEdits.update(listOf(id)) { n ->
            val sx = if (n.flipX) -dx else dx
            val sy = if (n.flipY) -dy else dy
            n.copy(crop = com.insula.gramtools.core.editing.CropMath.pan(n.crop, n.size.width, n.size.height, sx * n.size.width, sy * n.size.height))
        },
        id,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
        com.insula.gramtools.core.ui.GtIconButton(com.insula.gramtools.core.ui.R.drawable.gt_chevron_left, "Move left", { nudge(-NUDGE, 0f) })
        com.insula.gramtools.core.ui.GtIconButton(com.insula.gramtools.core.ui.R.drawable.gt_arrow_upward, "Move up", { nudge(0f, -NUDGE) })
        com.insula.gramtools.core.ui.GtIconButton(com.insula.gramtools.core.ui.R.drawable.gt_arrow_downward, "Move down", { nudge(0f, NUDGE) })
        com.insula.gramtools.core.ui.GtIconButton(com.insula.gramtools.core.ui.R.drawable.gt_chevron_right, "Move right", { nudge(NUDGE, 0f) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = {
            store.dispatch("Centre photo", com.insula.gramtools.core.editing.ImageEdits.update(listOf(id)) { n ->
                val c = n.crop
                n.copy(crop = com.insula.gramtools.core.model.ImageCrop((1f - c.width) / 2f, (1f - c.height) / 2f, (1f + c.width) / 2f, (1f + c.height) / 2f))
            })
        }) { Text("Centre") }
        androidx.compose.material3.OutlinedButton(onClick = onReset) { Text("Reset") }
    }
}

private const val MAX_CELL_ZOOM = 4f

/** How far a nudge moves the photo: a share of its frame. */
private const val NUDGE = 0.03f
