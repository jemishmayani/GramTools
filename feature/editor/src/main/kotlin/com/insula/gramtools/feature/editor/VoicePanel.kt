package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.VoiceEdits
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopChip
import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.clockTime

/**
 * Voice: records over the design from the playhead (it plays along, silently), and lists the
 * recordings; the picked one can be played, moved to the playhead, made louder or softer, or deleted.
 */
@Composable
fun VoicePanel(project: Project, store: EditorStore, vm: EditorViewModel, onRecord: () -> Unit) = PanelSurface {
    val recording by vm.recording.collectAsStateWithLifecycle()
    val picked by vm.pickedVoice.collectAsStateWithLifecycle()
    val playhead by vm.playhead.collectAsStateWithLifecycle()
    val now = recording
    if (now != null) {
        Text("Recording  ${clockTime(now.forMs)}", style = MaterialTheme.typography.titleMedium)
        LevelBar(now.level)
        Text(
            "Speak now. The design plays without sound so it isn't recorded too.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PopButton(vm::stopRecording, Modifier.padding(top = 8.dp), color = Pop.Pink) { Text("Stop") }
        return@PanelSurface
    }
    val from = if (playhead >= project.timeline.durationMs) 0L else playhead
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PopButton(onRecord) { Text("Record") }
        Text(
            if (project.timeline.durationMs > 0L) "Starts at ${clockTime(from)}, where the playhead is." else "This design doesn't move yet. It becomes as long as your recording.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
    }
    if (project.voice.isEmpty()) return@PanelSurface
    val v = project.voice.firstOrNull { it.id == picked } ?: project.voice.first()
    val asset = project.assets[v.assetId] ?: return@PanelSurface
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        project.voice.forEachIndexed { i, r ->
            PopChip("Recording ${i + 1} at ${clockTime(r.startMs)}", { vm.pickVoice(r.id) }, selected = r.id == v.id)
        }
    }
    // Drawn again when the waveform is ready.
    val ready by vm.clipFrames.version.collectAsStateWithLifecycle()
    Waveform(if (ready >= 0) vm.clipFrames.waveform(asset) else null, v.trimStartMs.toFloat() / asset.durationMs, (v.trimEndMs ?: asset.durationMs).toFloat() / asset.durationMs)
    val live = LiveEdit(store, "Voice volume")
    SliderRow("Volume", v.volume, 0f..1f, { "${(it * 100).toInt()}%" }, { x -> live.update(VoiceEdits.change(v.id) { it.copy(volume = x) }) }, live::finish, default = 1f)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.playRange(v.startMs, v.startMs + v.playMs(asset.durationMs)) }) { Text("Play") }
        OutlinedButton(onClick = { store.dispatch("Move recording", VoiceEdits.moveTo(v.id, vm.playhead.value)) }, enabled = playhead != v.startMs) { Text("Move to the playhead") }
        OutlinedButton(onClick = { vm.pause(); store.dispatch("Delete recording", VoiceEdits.remove(v.id)); vm.pickVoice(null) }) { Text("Delete") }
    }
}

/** How loud the microphone hears it now. */
@Composable
private fun LevelBar(level: Float) {
    val back = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(10.dp)) {
        drawRoundRect(back, cornerRadius = CornerRadius(size.height / 2f))
        // Speech is quiet on a straight scale: the square root shows it better.
        val w = size.width * kotlin.math.sqrt(level.coerceIn(0f, 1f))
        if (w > 0f) drawRoundRect(Pop.Mint, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2f))
    }
}

/** The voice recordings on the timeline, each a bar with its waveform: tap one to pick it, hold it, then drag, to move it. */
@Composable
internal fun VoiceLane(project: Project, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, mediaVersion: Int, view: State<TimelineWindow>, picked: String?, shownEnd: Long, onPick: (String) -> Unit) {
    if (project.voice.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val voices = project.voice.mapNotNull { v -> project.assets[v.assetId]?.let { Triple(v, it, if (mediaVersion >= 0) vm.clipFrames.waveform(it) else null) } }
    val latest by rememberUpdatedState(voices)
    val live = LiveEdit(store, "Move recording")
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current

    fun at(x: Float, width: Float): AudioTrack? = latest.lastOrNull { (v, a, _) ->
        x >= view.value.x(v.startMs, width) - 8f && x <= view.value.x(v.startMs + v.playMs(a.durationMs), width) + 8f
    }?.first
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Voice", style = MaterialTheme.typography.labelMedium, color = if (picked != null) colors.primary else colors.onSurface,
            modifier = Modifier.width(NAME_WIDTH).combinedClickable(onClickLabel = "Select a recording") { latest.firstOrNull()?.let { onPick(it.first.id) } },
        )
        Canvas(
            Modifier.weight(1f).height(TRACK_HEIGHT).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(Unit) { detectTapGestures { o -> at(o.x, size.width.toFloat())?.let { onPick(it.id) } } }
                .pointerInput(Unit) {
                    var held: AudioTrack? = null
                    var moved = 0f
                    // Held first: a plain slide scrolls the tracks.
                    detectDragGesturesAfterLongPress(
                        onDragStart = { o ->
                            held = at(o.x, size.width.toFloat())?.also {
                                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                vm.pause()
                                onPick(it.id)
                            }
                            moved = 0f
                        },
                        onDragEnd = { live.finish() },
                        onDragCancel = { live.finish() },
                    ) { change, by ->
                        val v = held ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        moved += by.x
                        live.update(VoiceEdits.moveTo(v.id, v.startMs + view.value.duration(moved, size.width.toFloat())))
                    }
                },
        ) {
            val w = size.width
            val win = view.value
            val pad = 3.dp.toPx()
            val round = CornerRadius(4.dp.toPx())
            for ((v, a, peaks) in voices) {
                val x0 = win.x(v.startMs, w)
                val x1 = win.x(v.startMs + v.playMs(a.durationMs), w)
                val bar = Size((x1 - x0).coerceAtLeast(2f), size.height - 2 * pad)
                drawRoundRect(Pop.Pink.copy(alpha = if (v.silent) 0.2f else 0.6f), Offset(x0, pad), bar, round)
                if (peaks != null) clipRect(left = x0.coerceAtLeast(0f), right = x1.coerceIn(0f, w)) {
                    val step = 3.dp.toPx()
                    val bars = ((x1 - x0) / step).toInt().coerceAtLeast(1)
                    for (i in 0 until bars) {
                        val x = x0 + i * step
                        if (x < -step || x > w) continue
                        val p = peaks[((i + 0.5f) / bars * peaks.size).toInt().coerceIn(0, peaks.size - 1)].coerceIn(0.05f, 1f)
                        val h = p * (size.height - 8.dp.toPx())
                        drawRect(Pop.Ink.copy(alpha = 0.7f), Offset(x, (size.height - h) / 2f), Size(2.dp.toPx(), h))
                    }
                }
                if (v.id == picked) drawRoundRect(Pop.Ink, Offset(x0, pad), bar, round, style = Stroke(1.5.dp.toPx()))
            }
            drawPastEnd(win, shownEnd, colors.surfaceContainerLow.copy(alpha = 0.75f))
            val px = win.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}
