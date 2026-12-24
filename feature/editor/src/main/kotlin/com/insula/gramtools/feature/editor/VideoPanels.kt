package com.insula.gramtools.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.insula.gramtools.core.model.VideoClip
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.ui.RangeGrip
import com.insula.gramtools.core.ui.RangeStrip
import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.clockTime
import kotlin.math.roundToInt

/**
 * Trim: the clip as a strip of its frames, with an in handle and an out handle. The canvas shows
 * the frame under the handle being dragged. A clip in a run of clips gets shorter or longer, and
 * the clips after it move up or along with it.
 */
@Composable
fun TrimPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val node = ids.singleOrNull()?.let { project.findNode(it) } as? ImageNode ?: return@PanelSurface
    val clip = node.video ?: return@PanelSurface
    val asset = project.assets[node.assetId] ?: return@PanelSurface
    val clipMs = asset.durationMs.coerceAtLeast(1L)
    val start = node.animation?.startMs ?: 0L
    val live = LiveEdit(store, "Trim")
    val version by vm.clipFrames.version.collectAsStateWithLifecycle()
    val frames = if (version >= 0) vm.clipFrames.strip(asset, 10) else null
    val from = clip.trimStartMs
    val to = clip.trimEndMs ?: clipMs
    Text("Drag the handles to choose the part that plays", style = MaterialTheme.typography.labelLarge)
    RangeStrip(
        totalMs = clipMs, fromMs = from, toMs = to,
        onChange = { a, b, grip ->
            live.update(com.insula.gramtools.core.editing.ClipRuns.trim(node.id, a, if (b >= clipMs) null else b))
            // Show the frame under the handle being dragged.
            vm.seek(if (grip == RangeGrip.END) start + ((b - a) / clip.speed).toLong() - 1L else start)
        },
        onDone = live::finish,
        label = "Part of the clip that plays",
        minMs = VideoEdits.MIN_PART_MS,
        modifier = Modifier.padding(vertical = 8.dp),
        background = {
            val f = frames ?: return@RangeStrip
            if (f.isEmpty()) return@RangeStrip
            val w = size.width / f.size
            f.forEachIndexed { i, bmp ->
                drawImage(
                    bmp.asImageBitmap(), srcOffset = IntOffset.Zero, srcSize = IntSize(bmp.width, bmp.height),
                    dstOffset = IntOffset((i * w).toInt(), 0), dstSize = IntSize(w.toInt() + 1, size.height.toInt()),
                )
            }
        },
    )
    Text(
        "${clockTime(from)} to ${clockTime(to)}  ·  plays for ${clockTime(clip.playMs(clipMs))}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.seek(start); vm.play() }) { Text("Play") }
        OutlinedButton(onClick = vm::splitClip) { Text("Cut at playhead") }
        if (from > 0L || clip.trimEndMs != null) {
            OutlinedButton(onClick = { store.dispatch("Trim", com.insula.gramtools.core.editing.ClipRuns.trim(node.id, 0L, null)) }) { Text("Whole clip") }
        }
    }
}

/** Speed & sound: how fast the clip plays, its sound and volume, looping; replace or use as cover. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel, onReplace: () -> Unit) = PanelSurface {
    val node = ids.singleOrNull()?.let { project.findNode(it) } as? ImageNode ?: return@PanelSurface
    val clip = node.video ?: return@PanelSurface
    val asset = project.assets[node.assetId] ?: return@PanelSurface
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
        listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 4f).forEach { s ->
            FilterChip(
                selected = clip.speed == s,
                // A clip in a run keeps its place: what follows moves up or along with it.
                onClick = { store.dispatch("Speed", com.insula.gramtools.core.editing.ClipRuns.retime(node.id) { it.copy(speed = s) }) },
                label = { Text(if (s < 1f) "${s}×" else "${s.toInt().takeIf { s % 1f == 0f } ?: s}×") },
            )
        }
    }
    // Any speed in between; the clips after it move up or along, as with the chips.
    val pace = LiveEdit(store, "Speed")
    SliderRow(
        "Any speed", clip.speed, VideoClip.MIN_SPEED..VideoClip.MAX_SPEED, { "%.2f×".format(it) },
        { v ->
            val s = ((v * 20f).roundToInt() / 20f).coerceIn(VideoClip.MIN_SPEED, VideoClip.MAX_SPEED)
            if (s != clip.speed) pace.update(com.insula.gramtools.core.editing.ClipRuns.retime(node.id) { it.copy(speed = s) })
        },
        pace::finish, default = 1f,
    )
    if (asset.hasAudio) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sound", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Switch(checked = !clip.silent, onCheckedChange = { on -> store.dispatch("Sound", VideoEdits.setMuted(ids, !on)) })
        }
        if (!clip.muted) {
            val vol = LiveEdit(store, "Volume")
            SliderRow("Volume", clip.volume, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> vol.update(VideoEdits.change(ids) { it.copy(volume = v) }) }, vol::finish, default = 1f)
            val fade = LiveEdit(store, "Sound fade")
            val longest = (clip.playMs(asset.durationMs.coerceAtLeast(1L)) / 1000f).coerceIn(0.5f, 5f)
            SliderRow("Fade in", clip.fadeInMs / 1000f, 0f..longest, { "%.1f s".format(it) }, { v -> fade.update(VideoEdits.change(ids) { it.copy(fadeInMs = (v * 1000).toLong()) }) }, fade::finish, default = 0f)
            SliderRow("Fade out", clip.fadeOutMs / 1000f, 0f..longest, { "%.1f s".format(it) }, { v -> fade.update(VideoEdits.change(ids) { it.copy(fadeOutMs = (v * 1000).toLong()) }) }, fade::finish, default = 0f)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Loop to fill its time", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = clip.loop, onCheckedChange = { on -> store.dispatch("Loop", VideoEdits.change(ids) { it.copy(loop = on) }) })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = vm::setCover) { Text("Use as cover") }
        OutlinedButton(onClick = onReplace) { Text("Replace clip") }
    }
}

/**
 * Music: the part of the song that plays (on its waveform), where it starts, volume, fades, and
 * lowering under clip sound; replace or remove it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPanel(project: Project, store: EditorStore, vm: EditorViewModel, onPick: () -> Unit) = PanelSurface {
    val track = project.audio.firstOrNull()
    val song = track?.let { project.assets[it.assetId] }
    if (track == null || song == null) {
        Text("Music plays under the whole design. Pick a song from your files (no permission needed).", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onPick, modifier = Modifier.padding(top = 8.dp)) { Text("Add music") }
        return@PanelSurface
    }
    val songS = song.durationMs.coerceAtLeast(1L) / 1000f
    val trim = LiveEdit(store, "Music part")
    Text("Part of the song", style = MaterialTheme.typography.labelLarge)
    Waveform(vm.clipFrames.waveform(song), track.trimStartMs.toFloat() / song.durationMs, (track.trimEndMs ?: song.durationMs).toFloat() / song.durationMs)
    RangeSlider(
        value = track.trimStartMs / 1000f..(track.trimEndMs ?: song.durationMs) / 1000f,
        onValueChange = { r ->
            val a = (r.start * 1000).toLong()
            val b = (r.endInclusive * 1000).toLong()
            if (b - a >= 500L) trim.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(trimStartMs = a, trimEndMs = if (b >= song.durationMs) null else b) })
        },
        onValueChangeFinished = trim::finish,
        valueRange = 0f..songS,
    )
    Text(
        "%.1f s to %.1f s  ·  plays for %.1f s".format(track.trimStartMs / 1000f, (track.trimEndMs ?: song.durationMs) / 1000f, track.playMs(song.durationMs) / 1000f),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val len = project.timeline.durationMs.coerceAtLeast(1000L)
    val live = LiveEdit(store, "Music")
    SliderRow("Starts at", track.startMs / 1000f, 0f..(len / 1000f), { "%.1f s".format(it) }, { v -> live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(startMs = (v * 1000).toLong()) }) }, live::finish)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Music on", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = !track.silent, onCheckedChange = { on -> store.dispatch(if (on) "Unmute music" else "Mute music", com.insula.gramtools.core.editing.MusicEdits.setMuted(!on)) })
    }
    SliderRow("Volume", track.volume, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(volume = v) }) }, live::finish, default = 1f)
    SliderRow("Fade in", track.fadeInMs / 1000f, 0f..5f, { "%.1f s".format(it) }, { v -> live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(fadeInMs = (v * 1000).toLong()) }) }, live::finish)
    SliderRow("Fade out", track.fadeOutMs / 1000f, 0f..5f, { "%.1f s".format(it) }, { v -> live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(fadeOutMs = (v * 1000).toLong()) }) }, live::finish)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Lower under clip sound and voice", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = track.duckUnderClips, onCheckedChange = { on -> store.dispatch("Music", com.insula.gramtools.core.editing.MusicEdits.change { it.copy(duckUnderClips = on) }) })
    }
    val cuts = androidx.compose.runtime.remember(project) { com.insula.gramtools.core.editing.MusicEdits.cuts(project) }
    Text(
        if (track.beats.isEmpty()) "Find the beat marks it on the timeline, so your cuts can land on it."
        else if (cuts.isEmpty()) "The beat is marked on the timeline. What you drag there snaps to it."
        else "The beat is marked on the timeline. Cut on the beat moves each change of photo or clip to the nearest one.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (track.beats.isEmpty()) OutlinedButton(onClick = vm::findBeats) { Text("Find the beat") }
        else {
            if (cuts.isNotEmpty()) OutlinedButton(onClick = vm::cutToBeats) { Text("Cut on the beat") }
            OutlinedButton(onClick = { store.dispatch("Remove beat marks", com.insula.gramtools.core.editing.MusicEdits.setBeats(emptyList())) }) { Text("Remove the marks") }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.seek(track.startMs); vm.play() }) { Text("Play") }
        OutlinedButton(onClick = vm::chooseSongPart) { Text("Choose part\u2026") }
        OutlinedButton(onClick = onPick) { Text("Replace song") }
        OutlinedButton(onClick = { vm.pause(); store.dispatch("Remove music", com.insula.gramtools.core.editing.MusicEdits.remove) }) { Text("Remove") }
    }
}

/** A song's loudness as bars, with the part that plays ([from]..[to], fractions) highlighted. */
@Composable
fun Waveform(peaks: FloatArray?, from: Float, to: Float, modifier: Modifier = Modifier) {
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outlineVariant
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(40.dp)) {
        val p = peaks ?: return@Canvas
        val bars = 100
        val bw = size.width / bars
        for (i in 0 until bars) {
            val v = (i * p.size / bars until (i + 1) * p.size / bars).maxOfOrNull { p[it] } ?: 0f
            val h = (v.coerceIn(0.03f, 1f)) * size.height
            val f = (i + 0.5f) / bars
            drawRect(if (f in from..to) on else off, androidx.compose.ui.geometry.Offset(i * bw + bw * 0.15f, (size.height - h) / 2f), androidx.compose.ui.geometry.Size(bw * 0.7f, h))
        }
    }
}
