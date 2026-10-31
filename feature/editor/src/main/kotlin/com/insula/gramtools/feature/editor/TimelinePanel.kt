package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.editing.AnimationEdits
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.R as UiR
import kotlin.math.abs

/**
 * Timeline: play and scrub the design, its length, and one bar per layer showing when it's on
 * screen and its In and Out. Drag a bar's ends to change when the layer enters and leaves, or its
 * middle to move it; bars snap to the playhead and to other bars. Tap a bar to select its layer.
 */
@Composable
fun TimelinePanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val len = project.timeline.durationMs
    if (len <= 0L) {
        Text("Add an animation (Animate) to give the design a timeline.", style = MaterialTheme.typography.bodyMedium)
        return@PanelSurface
    }
    val playing by vm.playing.collectAsStateWithLifecycle()
    val playhead = vm.playhead.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(if (playing) UiR.drawable.gt_pause else UiR.drawable.gt_play_arrow, if (playing) "Pause" else "Play", vm::togglePlay)
        TimeLabel(playhead, len)
        KeyframeButton(project, ids, store, vm)
    }
    // Scrubber: drag or tap to show any moment on the canvas.
    val lenState = rememberUpdatedState(len)
    Canvas(
        Modifier.fillMaxWidth().height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> vm.pause(); vm.seek((o.x / size.width * lenState.value).toLong()) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { vm.pause() }) { change, _ ->
                    vm.seek((change.position.x / size.width * lenState.value).toLong())
                }
            },
    ) {
        val y = size.height / 2f
        drawRoundRect(colors.surfaceContainerHighest, Offset(0f, y - 3.dp.toPx()), Size(size.width, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
        // A tick every second.
        val seconds = (lenState.value / 1000L).toInt()
        for (s in 1..seconds) {
            val x = s * 1000f / lenState.value * size.width
            drawLine(colors.outline, Offset(x, y - 6.dp.toPx()), Offset(x, y + 6.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
        val x = playhead.value.toFloat() / lenState.value * size.width
        drawCircle(colors.primary, 8.dp.toPx(), Offset(x, y))
    }
    // Redraw when picture strips and waveforms arrive.
    val mediaVersion by vm.clipFrames.version.collectAsStateWithLifecycle()
    // One bar per layer, front-most first, like the Layers list; the music lane at the bottom.
    Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        project.layers.asReversed().forEach { n -> LayerBar(project, n, n.id in ids, store, vm, playhead, mediaVersion) }
        MusicLane(project, store, vm, playhead, mediaVersion)
    }
}

@Composable
private fun TimeLabel(playhead: androidx.compose.runtime.State<Long>, len: Long) {
    Text("%.1f / %.1f s".format(playhead.value / 1000f, len / 1000f), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
}

/** Adds (or updates) a keyframe of the selected layer at the playhead. */
@Composable
private fun KeyframeButton(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) {
    val id = ids.singleOrNull() ?: return
    val node = project.layers.firstOrNull { it.id == id } ?: return
    androidx.compose.material3.TextButton(onClick = {
        store.dispatch("Keyframe", com.insula.gramtools.core.editing.KeyframeEdits.add(id, vm.playhead.value))
    }) { Text(if (com.insula.gramtools.core.editing.KeyframeEdits.hasKeyframes(node)) "Keyframe here" else "Add keyframe") }
}

private enum class Grip { START, END, MOVE }

@Composable
private fun LayerBar(project: Project, n: Node, selected: Boolean, store: EditorStore, vm: EditorViewModel, playhead: androidx.compose.runtime.State<Long>, mediaVersion: Int) {
    // A video layer shows a strip of its frames inside its bar.
    val clipAsset = (n as? com.insula.gramtools.core.model.ImageNode)?.takeIf { it.isVideo }?.let { project.assets[it.assetId] }
    val strip = clipAsset?.let { if (mediaVersion >= 0) vm.clipFrames.strip(it, STRIP_FRAMES) else null }
    val len = project.timeline.durationMs
    val a = n.animation
    val start = a?.startMs ?: 0L
    val end = a?.endMs ?: len
    val colors = MaterialTheme.colorScheme
    val others = remember(project.layers, n.id) {
        project.layers.filter { it.id != n.id }.flatMap { o -> listOfNotNull(o.animation?.startMs, o.animation?.endMs) }
    }
    val latest by rememberUpdatedState(Triple(start, end, len))
    val snapTo by rememberUpdatedState(others)
    val live = LiveEdit(store, "Time on screen")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            n.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) colors.primary else colors.onSurface,
            modifier = Modifier.width(84.dp).clickable { store.setSelection(setOf(n.id)) },
        )
        Canvas(
            Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(n.id) { detectTapGestures { store.setSelection(setOf(n.id)) } }
                .pointerInput(n.id) {
                    var grip = Grip.MOVE
                    var s0 = 0L
                    var e0 = 0L
                    var moved = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            vm.pause()
                            val (s, e, l) = latest
                            val sx = s.toFloat() / l * size.width
                            val ex = e.toFloat() / l * size.width
                            val near = 18.dp.toPx()
                            grip = when {
                                abs(o.x - sx) < near -> Grip.START
                                abs(o.x - ex) < near -> Grip.END
                                else -> Grip.MOVE
                            }
                            s0 = s
                            e0 = e
                            moved = 0f
                        },
                        onDragEnd = { live.finish() },
                        onDragCancel = { live.finish() },
                    ) { change, dx ->
                        change.consume()
                        moved += dx
                        val l = latest.third
                        val dms = (moved / size.width * l).toLong()
                        fun snap(ms: Long): Long {
                            val targets = snapTo + listOf(0L, l, vm.playhead.value)
                            val near = (l * 0.02f).toLong()
                            return targets.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= near } ?: ms
                        }
                        val (s, e) = when (grip) {
                            Grip.START -> snap(s0 + dms).coerceIn(0L, e0 - 100L) to e0
                            Grip.END -> s0 to snap(e0 + dms).coerceIn(s0 + 100L, l)
                            Grip.MOVE -> {
                                val span = e0 - s0
                                val ns = snap(s0 + dms).coerceIn(0L, l - span)
                                ns to ns + span
                            }
                        }
                        live.update(AnimationEdits.setWindow(n.id, s, if (e >= l) null else e))
                    }
                },
        ) {
            val w = size.width
            val x0 = start.toFloat() / len * w
            val x1 = end.toFloat() / len * w
            val barColor = if (selected) colors.primary else colors.secondary
            drawRoundRect(barColor.copy(alpha = 0.28f), Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            strip?.let { frames ->
                // The clip's frames, side by side across its time on screen.
                val fw = (x1 - x0) / frames.size
                val fh = size.height - 6.dp.toPx()
                frames.forEachIndexed { i, f ->
                    drawImage(
                        f.asImageBitmap(), srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(f.width, f.height),
                        dstOffset = androidx.compose.ui.unit.IntOffset((x0 + i * fw).toInt(), 3.dp.toPx().toInt()),
                        dstSize = androidx.compose.ui.unit.IntSize(fw.toInt().coerceAtLeast(1), fh.toInt()), alpha = 0.85f,
                    )
                }
            }
            // In and Out: the stronger parts at the ends.
            a?.enter?.let { m ->
                val ix0 = (start + m.delayMs).toFloat() / len * w
                val ix1 = (start + m.delayMs + m.durationMs).coerceAtMost(end).toFloat() / len * w
                drawRoundRect(barColor.copy(alpha = 0.75f), Offset(ix0, 3.dp.toPx()), Size((ix1 - ix0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            }
            a?.exit?.let { m ->
                val ox1 = (end - m.delayMs).toFloat() / len * w
                val ox0 = (end - m.delayMs - m.durationMs).coerceAtLeast(start).toFloat() / len * w
                drawRoundRect(barColor.copy(alpha = 0.75f), Offset(ox0, 3.dp.toPx()), Size((ox1 - ox0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            }
            // Grips at both ends.
            drawRoundRect(barColor, Offset(x0, 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawRoundRect(barColor, Offset(x1 - 3.dp.toPx(), 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
            // Keyframes as dots.
            com.insula.gramtools.core.editing.KeyframeEdits.times(n).forEach { t ->
                drawCircle(colors.tertiary, 4.dp.toPx(), Offset(t.toFloat() / len * w, size.height / 2f))
            }
            val px = playhead.value.toFloat() / len * w
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

private const val STRIP_FRAMES = 8

/** The music: its time on the design with the song's waveform; drag it to move where the music starts. */
@Composable
private fun MusicLane(project: Project, store: EditorStore, vm: EditorViewModel, playhead: androidx.compose.runtime.State<Long>, mediaVersion: Int) {
    val track = project.audio.firstOrNull() ?: return
    val song = project.assets[track.assetId] ?: return
    val len = project.timeline.durationMs.coerceAtLeast(1L)
    val colors = MaterialTheme.colorScheme
    val peaks = if (mediaVersion >= 0) vm.clipFrames.waveform(song) else null
    val latest by rememberUpdatedState(track)
    val live = LiveEdit(store, "Music start")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Music", style = MaterialTheme.typography.labelMedium, color = colors.tertiary, modifier = Modifier.width(84.dp))
        Canvas(
            Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(track.id) {
                    var start0 = 0L
                    var moved = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { vm.pause(); start0 = latest.startMs; moved = 0f },
                        onDragEnd = { live.finish() },
                        onDragCancel = { live.finish() },
                    ) { change, dx ->
                        change.consume()
                        moved += dx
                        val ms = (start0 + moved / size.width * len).toLong().coerceIn(0L, len - 100L)
                        live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(startMs = ms) })
                    }
                },
        ) {
            val w = size.width
            val x0 = track.startMs.toFloat() / len * w
            val x1 = ((track.startMs + track.playMs(song.durationMs)).coerceAtMost(len)).toFloat() / len * w
            drawRoundRect(colors.tertiary.copy(alpha = 0.25f), Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            peaks?.let { p ->
                // The used part of the song's waveform across the bar.
                val from = track.trimStartMs.toFloat() / song.durationMs
                val span = track.playMs(song.durationMs).toFloat() / song.durationMs
                val bars = ((x1 - x0) / 3.dp.toPx()).toInt().coerceAtLeast(1)
                for (i in 0 until bars) {
                    val f = from + span * (i + 0.5f) / bars
                    val v = p[(f * p.size).toInt().coerceIn(0, p.size - 1)].coerceIn(0.05f, 1f)
                    val h = v * (size.height - 8.dp.toPx())
                    drawRect(colors.tertiary, Offset(x0 + i * 3.dp.toPx(), (size.height - h) / 2f), Size(2.dp.toPx(), h))
                }
            }
            val px = playhead.value.toFloat() / len * w
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}
