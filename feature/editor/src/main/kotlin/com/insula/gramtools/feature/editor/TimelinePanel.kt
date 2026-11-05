package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.editing.AnimationEdits
import android.graphics.Bitmap
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.VideoEdits
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.VideoClip
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.R as UiR
import kotlin.math.abs

/**
 * Timeline: play and scrub the design, its length, and one bar per layer showing when it's on
 * screen and its In and Out. Drag a bar's ends to change when the layer enters and leaves, or its
 * middle to move it; a video's ends trim its clip. Bars snap to the playhead and to other bars.
 * Tap a bar to select its layer. Pinch the lanes to zoom in on a moment (two fingers also slide
 * along); the scrubber above always shows the whole design, with the part in view marked.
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
    var window by remember { mutableStateOf(TimelineWindow(len)) }
    val view = rememberUpdatedState(window.forLength(len))
    // While zoomed, the view follows the playhead (playing, or scrubbing to a moment out of view).
    LaunchedEffect(Unit) {
        snapshotFlow { playhead.value }.collect { t -> window = view.value.showing(t) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(if (playing) UiR.drawable.gt_pause else UiR.drawable.gt_play_arrow, if (playing) "Pause" else "Play", vm::togglePlay)
        TimeLabel(playhead, len)
        KeyframeButton(project, ids, store, vm)
        androidx.compose.material3.TextButton(onClick = { window = view.value.toggle(playhead.value) }) {
            Text(if (view.value.zoomed) "Fit (%.1f\u00d7)".format(view.value.zoom) else "Zoom")
        }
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
        // The part the lanes show, when zoomed.
        val v = view.value
        if (v.zoomed) {
            val vx0 = v.startMs.toFloat() / lenState.value * size.width
            val vx1 = v.endMs.toFloat() / lenState.value * size.width
            drawRoundRect(colors.primary.copy(alpha = 0.14f), Offset(vx0, 0f), Size(vx1 - vx0, size.height), CornerRadius(4.dp.toPx()))
        }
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
    Column(
        Modifier.pinchToZoom(view) { window = it }
            .heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Ruler(view)
        project.layers.asReversed().forEach { n -> LayerBar(project, n, n.id in ids, store, vm, playhead, mediaVersion, view) }
        MusicLane(project, store, vm, playhead, mediaVersion, view)
    }
}

/** Room for the layer names on the left of every lane. */
private val NAME_WIDTH = 84.dp

/** Two fingers anywhere on the lanes zoom and slide the view; one finger is left to the bars. */
private fun Modifier.pinchToZoom(view: State<TimelineWindow>, onChange: (TimelineWindow) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val lane = NAME_WIDTH.toPx()
                val width = size.width - lane
                val focus = event.calculateCentroid(useCurrent = true).x - lane
                onChange(view.value.pinch(event.calculateZoom(), event.calculatePan().x, focus, width))
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Time marks above the lanes, closer together as you zoom in. */
@Composable
private fun Ruler(view: State<TimelineWindow>) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    Row {
        Spacer(Modifier.width(NAME_WIDTH))
        Canvas(Modifier.weight(1f).height(16.dp).clipToBounds()) {
            val v = view.value
            val step = TimelineWindow.tickStep(v.spanMs, size.width, 56.dp.toPx())
            var t = (v.startMs / step) * step
            while (t <= v.endMs) {
                val x = v.x(t, size.width)
                drawLine(colors.outline, Offset(x, size.height - 5.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                val label = if (step % 1000L == 0L) "${t / 1000}s" else "%.${if (step == 250L) 2 else 1}fs".format(t / 1000f)
                drawText(measurer, label, Offset(x + 2.dp.toPx(), 0f), style)
                t += step
            }
        }
    }
}

@Composable
private fun TimeLabel(playhead: State<Long>, len: Long) {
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
private fun LayerBar(project: Project, n: Node, selected: Boolean, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, mediaVersion: Int, view: State<TimelineWindow>) {
    // A video layer shows a strip of its frames inside its bar.
    val clipNode = (n as? ImageNode)?.takeIf { it.isVideo }
    val strip = clipNode?.let { node ->
        val asset = project.assets[node.assetId] ?: return@let null
        val clip = node.video ?: return@let null
        val frames = (if (mediaVersion >= 0) vm.clipFrames.strip(asset, STRIP_FRAMES) else null) ?: return@let null
        ClipStrip(frames, clip, asset.durationMs.coerceAtLeast(1L))
    }
    val len = project.timeline.durationMs
    val a = n.animation
    val start = a?.startMs ?: 0L
    val end = a?.endMs ?: len
    val colors = MaterialTheme.colorScheme
    val others = remember(project.layers, n.id) {
        project.layers.filter { it.id != n.id }.flatMap { o -> listOfNotNull(o.animation?.startMs, o.animation?.endMs) }
    }
    val latest by rememberUpdatedState(Triple(start, end, len))
    val latestClip by rememberUpdatedState(clipNode)
    val snapTo by rememberUpdatedState(others)
    val live = LiveEdit(store, "Time on screen")
    val trimLive = LiveEdit(store, "Trim clip")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            n.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) colors.primary else colors.onSurface,
            modifier = Modifier.width(NAME_WIDTH).clickable { store.setSelection(setOf(n.id)) },
        )
        Canvas(
            Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(n.id) { detectTapGestures { store.setSelection(setOf(n.id)) } }
                .pointerInput(n.id) {
                    var grip = Grip.MOVE
                    var s0 = 0L
                    var e0 = 0L
                    var moved = 0f
                    var clip0: ImageNode? = null
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            vm.pause()
                            val (s, e, _) = latest
                            val sx = view.value.x(s, size.width.toFloat())
                            val ex = view.value.x(e, size.width.toFloat())
                            val near = 18.dp.toPx()
                            grip = when {
                                abs(o.x - sx) < near -> Grip.START
                                abs(o.x - ex) < near -> Grip.END
                                else -> Grip.MOVE
                            }
                            s0 = s
                            e0 = e
                            clip0 = latestClip
                            moved = 0f
                        },
                        onDragEnd = { live.finish(); trimLive.finish() },
                        onDragCancel = { live.finish(); trimLive.finish() },
                    ) { change, dx ->
                        change.consume()
                        moved += dx
                        val l = latest.third
                        val dms = view.value.duration(moved, size.width.toFloat())
                        fun snap(ms: Long): Long {
                            val targets = snapTo + listOf(0L, l, vm.playhead.value)
                            val near = (view.value.spanMs * 0.02f).toLong()
                            return targets.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= near } ?: ms
                        }
                        // A video's ends trim its clip, so the pictures stay at their moments.
                        val c = clip0
                        if (c != null && grip != Grip.MOVE) {
                            trimLive.update(
                                if (grip == Grip.START) VideoEdits.trimHead(c, snap(s0 + dms)) else VideoEdits.trimTail(c, snap(e0 + dms)),
                            )
                            return@detectHorizontalDragGestures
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
            val v = view.value
            val x0 = v.x(start, w)
            val x1 = v.x(end, w)
            val barColor = if (selected) colors.primary else colors.secondary
            drawRoundRect(barColor.copy(alpha = 0.28f), Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            strip?.let { drawClipStrip(it, start, end, v) }
            // In and Out: the stronger parts at the ends.
            a?.enter?.let { m ->
                val ix0 = v.x(start + m.delayMs, w)
                val ix1 = v.x((start + m.delayMs + m.durationMs).coerceAtMost(end), w)
                drawRoundRect(barColor.copy(alpha = 0.75f), Offset(ix0, 3.dp.toPx()), Size((ix1 - ix0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            }
            a?.exit?.let { m ->
                val ox1 = v.x(end - m.delayMs, w)
                val ox0 = v.x((end - m.delayMs - m.durationMs).coerceAtLeast(start), w)
                drawRoundRect(barColor.copy(alpha = 0.75f), Offset(ox0, 3.dp.toPx()), Size((ox1 - ox0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            }
            // Grips at both ends.
            drawRoundRect(barColor, Offset(x0, 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawRoundRect(barColor, Offset(x1 - 3.dp.toPx(), 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
            // Keyframes as dots.
            com.insula.gramtools.core.editing.KeyframeEdits.times(n).forEach { t ->
                drawCircle(colors.tertiary, 4.dp.toPx(), Offset(v.x(t, w), size.height / 2f))
            }
            val px = v.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

private const val STRIP_FRAMES = 16

/** A video layer's picture strip: [frames] spread evenly over its [clipMs]-long file, and its [clip] settings. */
private data class ClipStrip(val frames: List<Bitmap>, val clip: VideoClip, val clipMs: Long)

/**
 * The clip's pictures across the part of its bar where it plays (all of it when looping): each
 * tile shows the clip moment at that design moment, so a trimmed clip shows only what's left.
 */
private fun DrawScope.drawClipStrip(strip: ClipStrip, start: Long, end: Long, v: TimelineWindow) {
    val (frames, clip, clipMs) = strip
    val first = frames.first()
    val top = 3.dp.toPx()
    val fh = size.height - 2 * top
    val tile = (fh * first.width / first.height.coerceAtLeast(1)).coerceAtLeast(8.dp.toPx())
    val playEnd = if (clip.loop) end else (start + clip.playMs(clipMs)).coerceAtMost(end)
    val x0 = v.x(start, size.width)
    val x1 = v.x(playEnd, size.width)
    clipRect(left = x0.coerceAtLeast(0f), right = x1.coerceAtMost(size.width)) {
        // Only the tiles in view are drawn.
        var i = ((0f - x0) / tile).toInt().coerceAtLeast(0)
        while (x0 + i * tile < minOf(x1, size.width)) {
            val tx = x0 + i * tile
            val local = v.duration(tx + tile / 2f - x0, size.width)
            val src = clip.sourceAt(local, clipMs)
            val f = frames[(src * frames.size / clipMs).toInt().coerceIn(0, frames.size - 1)]
            drawImage(
                f.asImageBitmap(), srcOffset = IntOffset.Zero, srcSize = IntSize(f.width, f.height),
                dstOffset = IntOffset(tx.toInt(), top.toInt()), dstSize = IntSize(tile.toInt() + 1, fh.toInt()), alpha = 0.85f,
            )
            i++
        }
    }
}

/** The music: its time on the design with the song's waveform; drag it to move where the music starts. */
@Composable
private fun MusicLane(project: Project, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, mediaVersion: Int, view: State<TimelineWindow>) {
    val track = project.audio.firstOrNull() ?: return
    val song = project.assets[track.assetId] ?: return
    val len = project.timeline.durationMs.coerceAtLeast(1L)
    val colors = MaterialTheme.colorScheme
    val peaks = if (mediaVersion >= 0) vm.clipFrames.waveform(song) else null
    val latest by rememberUpdatedState(track)
    val live = LiveEdit(store, "Music start")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Music", style = MaterialTheme.typography.labelMedium, color = colors.tertiary, modifier = Modifier.width(NAME_WIDTH))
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
                        val ms = (start0 + view.value.duration(moved, size.width.toFloat())).coerceIn(0L, len - 100L)
                        live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(startMs = ms) })
                    }
                },
        ) {
            val w = size.width
            val v = view.value
            val x0 = v.x(track.startMs, w)
            val x1 = v.x((track.startMs + track.playMs(song.durationMs)).coerceAtMost(len), w)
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
            val px = v.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}
