package com.insula.gramtools.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.Motion
import com.insula.gramtools.core.ui.GtToggleButton
import kotlin.math.roundToInt
import com.insula.gramtools.core.ui.R as UiR

/** One visible row: a node, its nesting depth, and its place among its siblings. */
data class LayerRow(val node: Node, val depth: Int, val index: Int, val siblingCount: Int)

/** Rows front-most first, children under their expanded group. */
fun layerRows(project: Project, collapsed: Set<String>): List<LayerRow> {
    val rows = mutableListOf<LayerRow>()
    fun add(nodes: List<Node>, depth: Int) {
        for (i in nodes.indices.reversed()) {
            val n = nodes[i]
            rows += LayerRow(n, depth, i, nodes.size)
            if (n is GroupNode && n.id !in collapsed) add(n.children, depth + 1)
        }
    }
    add(project.layers, 0)
    return rows
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersSheet(
    project: Project,
    selection: Set<String>,
    store: EditorStore,
    vm: EditorViewModel,
    onDismiss: () -> Unit,
) {
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    var checkboxes by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Node?>(null) }
    // The layer dragged last.
    var dropped by remember { mutableStateOf<String?>(null) }
    val rows = layerRows(project, collapsed)
    val rowHeight = 52.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Layers", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
            GtToggleButton(UiR.drawable.gt_check_box, "Select multiple", checkboxes) { checkboxes = it }
            GtIconButton(UiR.drawable.gt_ad_group, "Group", vm::groupSelection, enabled = selection.size >= 2)
            GtIconButton(
                UiR.drawable.gt_ad_group_off, "Ungroup", vm::ungroupSelection,
                enabled = selection.size == 1 && rows.any { it.node.id in selection && it.node is GroupNode },
            )
        }
        if (rows.isEmpty()) {
            Text(
                "No layers yet. Add photos, text or shapes from the toolbar.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).navigationBarsPadding()) {
            items(rows, key = { it.node.id }) { row ->
                LayerRowItem(
                    // The rest glide to their new places; the one that was dragged is there already.
                    modifier = if (row.node.id == dropped) Modifier else Modifier.animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.glide(androidx.compose.ui.unit.IntOffset(1, 1)), fadeOutSpec = Motion.quick()),
                    row = row,
                    selected = row.node.id in selection,
                    checkboxes = checkboxes,
                    collapsed = row.node.id in collapsed,
                    rowHeight = rowHeight,
                    rowPx = rowPx,
                    onSelect = {
                        val id = row.node.id
                        vm.select(if (checkboxes) (if (id in selection) selection - id else selection + id) else setOf(id))
                    },
                    onRename = { renaming = row.node },
                    onToggleCollapsed = { dropped = null; collapsed = if (row.node.id in collapsed) collapsed - row.node.id else collapsed + row.node.id },
                    onHidden = { store.dispatch("Hide", Edits.setHidden(listOf(row.node.id), it)) },
                    onLocked = { store.dispatch("Lock", Edits.setLocked(listOf(row.node.id), it)) },
                    onMove = { steps ->
                        dropped = row.node.id
                        // Rows are front-most first, so moving down the list moves backward.
                        val target = (row.index - steps).coerceIn(0, row.siblingCount - 1)
                        if (target != row.index) store.dispatch("Reorder", Edits.moveToIndex(row.node.id, target))
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    renaming?.let { node ->
        var name by remember(node.id) { mutableStateOf(node.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename layer") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    store.dispatch("Rename", Edits.rename(node.id, name))
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LayerRowItem(
    modifier: Modifier,
    row: LayerRow,
    selected: Boolean,
    checkboxes: Boolean,
    collapsed: Boolean,
    rowHeight: androidx.compose.ui.unit.Dp,
    rowPx: Float,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onToggleCollapsed: () -> Unit,
    onHidden: (Boolean) -> Unit,
    onLocked: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    var dragY by remember(row.node.id, row.index) { mutableFloatStateOf(0f) }
    val node = row.node
    val icon = when {
        node is GroupNode -> UiR.drawable.gt_ad_group
        node is com.insula.gramtools.core.model.CollageNode -> UiR.drawable.gt_collage
        node is com.insula.gramtools.core.model.ImageNode -> if (node.video != null) UiR.drawable.gt_movie else UiR.drawable.gt_photo_library
        node is com.insula.gramtools.core.model.TextNode -> UiR.drawable.gt_title
        node is ShapeNode && node.shape == ShapeType.ELLIPSE -> UiR.drawable.gt_circle
        else -> UiR.drawable.gt_rectangle
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(rowHeight)
            .zIndex(if (dragY != 0f) 1f else 0f)
            .graphicsLayer { translationY = dragY }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .background(if (selected) MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f) else Color.Transparent)
            .combinedClickable(onClick = onSelect, onLongClick = onRename)
            .padding(start = (12 + row.depth * 20).dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checkboxes) Checkbox(checked = selected, onCheckedChange = { onSelect() })
        if (node is GroupNode) {
            GtIconButton(if (collapsed) UiR.drawable.gt_chevron_right else UiR.drawable.gt_expand_more, if (collapsed) "Expand" else "Collapse", onToggleCollapsed)
        }
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
        Text(
            node.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).alpha(if (node.hidden) 0.45f else 1f),
        )
        GtIconButton(if (node.hidden) UiR.drawable.gt_visibility_off else UiR.drawable.gt_visibility, if (node.hidden) "Show" else "Hide", { onHidden(!node.hidden) })
        GtIconButton(if (node.locked) UiR.drawable.gt_lock else UiR.drawable.gt_lock_open, if (node.locked) "Unlock" else "Lock", { onLocked(!node.locked) })
        Box(
            Modifier.size(40.dp).pointerInput(row.node.id, row.index) {
                detectDragGestures(
                    onDragEnd = {
                        val steps = (dragY / rowPx).roundToInt()
                        dragY = 0f
                        if (steps != 0) onMove(steps)
                    },
                    onDragCancel = { dragY = 0f },
                ) { change, amount ->
                    change.consume()
                    // Stay within this object's siblings.
                    val min = -(row.siblingCount - 1 - row.index) * rowPx
                    val max = row.index * rowPx
                    dragY = (dragY + amount.y).coerceIn(min, max)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(UiR.drawable.gt_drag_indicator), contentDescription = "Drag to reorder", Modifier.width(20.dp))
        }
    }
}
