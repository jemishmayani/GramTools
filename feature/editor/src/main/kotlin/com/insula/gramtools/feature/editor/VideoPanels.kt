package com.insula.gramtools.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.VideoEdits
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.SliderRow

/**
 * Clip: the part of the video that plays (trim, with the canvas showing the frame under the handle),
 * speed, sound, loop, and split at the playhead, cover and replace.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel, onReplace: () -> Unit) = PanelSurface {
    val node = ids.singleOrNull()?.let { project.findNode(it) } as? ImageNode ?: return@PanelSurface
    val clip = node.video ?: return@PanelSurface
    val asset = project.assets[node.assetId] ?: return@PanelSurface
    val lengthS = (asset.durationMs.coerceAtLeast(1L)) / 1000f
    val start = node.animation?.startMs ?: 0L
    val live = LiveEdit(store, "Trim")

    Text("Part that plays", style = MaterialTheme.typography.labelLarge)
    val from = clip.trimStartMs / 1000f
    val to = (clip.trimEndMs ?: asset.durationMs) / 1000f
    RangeSlider(
        value = from..to,
        onValueChange = { r ->
            val a = (r.start * 1000).toLong()
            val b = (r.endInclusive * 1000).toLong()
            if (b - a < VideoEdits.MIN_PART_MS) return@RangeSlider
            val movedStart = a != clip.trimStartMs
            live.update(VideoEdits.change(ids) { it.copy(trimStartMs = a, trimEndMs = if (b >= asset.durationMs) null else b) })
            // Show the frame under the handle being dragged.
            vm.seek(if (movedStart) start else start + ((b - a) / clip.speed).toLong() - 1L)
        },
        onValueChangeFinished = live::finish,
        valueRange = 0f..lengthS,
    )
    Text(
        "%.1f s to %.1f s  ·  plays for %.1f s".format(from, to, clip.playMs(asset.durationMs) / 1000f),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
        listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 4f).forEach { s ->
            FilterChip(
                selected = clip.speed == s,
                onClick = { store.dispatch("Speed", VideoEdits.change(ids) { it.copy(speed = s) }) },
                label = { Text(if (s < 1f) "${s}×" else "${s.toInt().takeIf { s % 1f == 0f } ?: s}×") },
            )
        }
    }
    if (asset.hasAudio) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sound", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Switch(checked = !clip.muted, onCheckedChange = { on -> store.dispatch("Sound", VideoEdits.change(ids) { it.copy(muted = !on) }) })
        }
        if (!clip.muted) {
            val vol = LiveEdit(store, "Volume")
            SliderRow("Volume", clip.volume, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> vol.update(VideoEdits.change(ids) { it.copy(volume = v) }) }, vol::finish, default = 1f)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Loop to fill its time", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = clip.loop, onCheckedChange = { on -> store.dispatch("Loop", VideoEdits.change(ids) { it.copy(loop = on) }) })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = vm::splitClip) { Text("Split at playhead") }
        OutlinedButton(onClick = vm::setCover) { Text("Use as cover") }
        OutlinedButton(onClick = onReplace) { Text("Replace clip") }
    }
}
