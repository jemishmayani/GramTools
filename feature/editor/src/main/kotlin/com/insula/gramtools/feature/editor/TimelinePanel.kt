package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.insula.gramtools.core.editing.KeyedProperty
import com.insula.gramtools.core.editing.TimelineEdits
import com.insula.gramtools.core.editing.VideoEdits
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.VideoClip
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.detectSideDrag
import com.insula.gramtools.core.ui.R as UiR
import kotlin.math.abs

/**
 * The Timeline view's tracks, like a phone video editor: play and scrub the design, its total
 * length (tap it to set it), and its layers in rows, front-most first, with the music at the
 * bottom; photos and clips that follow one another share a row. A finger sliding sideways scrolls the
 * tracks through time and never changes anything by itself. Tap a bar to select its layer, then
 * drag its ends to trim it (a video's clip trims with it); hold a bar, then drag, to move it. Bars
 * snap to the playhead and to each other while [Snap] is on. Drag the flag at the design's end to
 * make it longer or shorter; the space after it is greyed. Hold a name for Hide, Lock, Mute, Move
 * up or down. Pinch the tracks (or − and +) to zoom; ◀ ▶ step between edit points. The selected
 * layer's keyframes get their own lanes of diamonds.
 */
@Composable
fun TimelineEditor(
    project: Project,
    ids: List<String>,
    store: EditorStore,
    vm: EditorViewModel,
    ripple: Boolean,
    onRipple: (Boolean) -> Unit,
    musicPicked: Boolean,
    onMusicPicked: (Boolean) -> Unit,
    onTotal: () -> Unit,
    modifier: Modifier = Modifier,
    /** Shown once, until it's closed: how the tracks work. Null when it was. */
    onTipSeen: (() -> Unit)? = null,
) = androidx.compose.material3.Surface(
    modifier.fillMaxWidth(),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = androidx.compose.foundation.BorderStroke(com.insula.gramtools.core.ui.Pop.Outline, com.insula.gramtools.core.ui.LocalPop.current.line),
) { Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
    val len = project.timeline.durationMs
    if (len <= 0L) {
        Text(
            "This design doesn't move yet. Give it a length to start a timeline, or animate something.",
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp),
        )
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5_000L, 10_000L, 15_000L).forEach { ms ->
                com.insula.gramtools.core.ui.PopChip("${ms / 1000} s", { store.dispatch("Total length", com.insula.gramtools.core.editing.TimelineEdits.setTotal(ms)) })
            }
        }
        return@Column
    }
    val playing by vm.playing.collectAsStateWithLifecycle()
    val playhead = vm.playhead.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    // While the end marker is dragged: where it is now (the design changes when it's let go).
    var endDrag by remember { mutableStateOf<Long?>(null) }
    // A design of many short bars opens close enough to read them; the rest is a slide away.
    var window by remember {
        val shortest = project.layers.filter { it.animation != null }.minOfOrNull { TimelineEdits.endOf(project, it) - (it.animation?.startMs ?: 0L) }
        mutableStateOf(TimelineWindow.opening(TimelineWindow.withRoom(len), shortest))
    }
    val view = rememberUpdatedState(window.forLength(TimelineWindow.withRoom(maxOf(len, endDrag ?: 0L))))
    // While zoomed, the view follows the playhead (playing, or scrubbing to a moment out of view),
    // unless it was slid elsewhere while playing: then it stays there until the playhead comes by.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(playing) { follow = true }
    LaunchedEffect(Unit) {
        snapshotFlow { playhead.value }.collect { t ->
            if (t in view.value.startMs..view.value.endMs) follow = true
            if (follow) window = view.value.showing(t)
        }
    }
    var tracksWidth by remember { mutableIntStateOf(0) }
    val nameWidth = with(LocalDensity.current) { NAME_WIDTH.toPx() }
    // What's left of a slide too small for a whole millisecond, for the next one.
    var rest by remember { mutableFloatStateOf(0f) }
    val slide = rememberScrollableState { dx ->
        val lane = (tracksWidth - nameWidth).coerceAtLeast(1f)
        val v = view.value
        val want = rest - dx / lane * v.spanMs
        val to = v.slid(want.toLong())
        val moved = to.startMs != v.startMs || abs(want) < 1f
        rest = if (moved) want - want.toLong() else 0f
        if (to != v) {
            follow = false
            window = to
        }
        // At either end it lets go, so a flung slide stops there.
        if (moved) dx else 0f
    }
    val voicePicked by vm.pickedVoice.collectAsStateWithLifecycle()
    val linePicked by vm.pickedLine.collectAsStateWithLifecycle()
    LaunchedEffect(ids) { if (ids.isNotEmpty()) { onMusicPicked(false); vm.pickVoice(null); vm.pickLine(null) } }
    var snap by remember { mutableStateOf(true) }
    // The keyframe picked in a lane (its layer, moment and property; null property = all of them).
    var picked by remember { mutableStateOf<PickedKey?>(null) }
    LaunchedEffect(ids) {
        val p = picked
        if (p != null && p.id !in ids) picked = null
    }
    val points = remember(project) { com.insula.gramtools.core.editing.TimelineEdits.editPoints(project) }
    fun jump(t: Long) {
        vm.pause()
        vm.seek(t)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(if (playing) UiR.drawable.gt_pause else UiR.drawable.gt_play_arrow, if (playing) "Pause" else "Play", vm::togglePlay)
        GtIconButton(UiR.drawable.gt_skip_previous, "Previous edit point", { jump(points.lastOrNull { it < playhead.value } ?: 0L) })
        GtIconButton(UiR.drawable.gt_skip_next, "Next edit point", { jump(points.firstOrNull { it > playhead.value } ?: len) })
        Text(com.insula.gramtools.core.ui.clockTime(playhead.value), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 6.dp))
        // The design's total length: tap to set it.
        com.insula.gramtools.core.ui.PopChip("${com.insula.gramtools.core.ui.clockTime(len)} total", onTotal, color = com.insula.gramtools.core.ui.Pop.Butter)
        Spacer(Modifier.width(4.dp))
        GtIconButton(UiR.drawable.gt_remove, "Zoom out", { window = view.value.pinch(0.5f, 0f, view.value.x(playhead.value, 1000f), 1000f) }, enabled = view.value.zoomed)
        GtIconButton(UiR.drawable.gt_add, "Zoom in", { window = view.value.pinch(2f, 0f, view.value.x(playhead.value, 1000f), 1000f) })
        com.insula.gramtools.core.ui.GtToggleButton(UiR.drawable.gt_magnet, "Snap", snap, onCheckedChange = { snap = it })
        com.insula.gramtools.core.ui.GtToggleButton(UiR.drawable.gt_ripple, "Ripple", ripple, onCheckedChange = onRipple)
        KeyframeButtons(project, ids, store, vm, playhead) { picked = it }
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
            val vx0 = (v.startMs.toFloat() / lenState.value * size.width).coerceAtMost(size.width)
            val vx1 = (v.endMs.toFloat() / lenState.value * size.width).coerceAtMost(size.width)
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
    onTipSeen?.let {
        com.insula.gramtools.core.ui.TipCard(
            "Slide the tracks sideways to scroll. Tap a bar to pick it, then drag its ends to trim. Hold a bar to move it.",
            onDismiss = it, modifier = Modifier.padding(top = 4.dp),
        )
    }
    // Redraw when picture strips and waveforms arrive.
    val mediaVersion by vm.clipFrames.version.collectAsStateWithLifecycle()
    // One bar per layer, front-most first, like the Layers list; the music lane at the bottom.
    Column(
        Modifier.weight(1f, fill = false).onSizeChanged { tracksWidth = it.width }.pinchToZoom(view) { window = it }
            .scrollable(slide, Orientation.Horizontal, enabled = window.zoomed)
            .verticalScroll(rememberScrollState()).padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Ruler(
            view, len, endDrag,
            onEnd = { t ->
                vm.pause()
                endDrag = t.coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)
            },
            snapTo = if (snap) listOf(TimelineEdits.contentEnd(project), playhead.value) + project.audio.map { TimelineEdits.musicEnd(project, it) } else emptyList(),
            onDone = { keep ->
                val t = endDrag
                endDrag = null
                if (keep && t != null && t != len) {
                    store.dispatch("Total length", TimelineEdits.setTotal(t))
                    if (playhead.value > t) vm.seek(t)
                }
            },
            onSlide = { window = view.value.slid(it) },
            onTap = { t -> jump(t.coerceIn(0L, len)) },
        )
        // What letting go here would do.
        endDrag?.let { t ->
            val effect = lengthEffectWords(TimelineEdits.effectOf(project, t))
            Text(
                "The design will be ${com.insula.gramtools.core.ui.clockTime(t)} long." + (effect?.let { " $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = NAME_WIDTH),
            )
        }
        // The rows stay as they are while a bar in them is held, and settle when it's let go.
        var heldRows by remember { mutableStateOf<List<List<String>>?>(null) }
        val rows = remember(project, heldRows) {
            val held = heldRows ?: return@remember TimelineEdits.rows(project)
            val byId = project.layers.associateBy { it.id }
            held.map { row -> row.mapNotNull(byId::get).sortedBy { it.animation?.startMs ?: 0L } }.filter { it.isNotEmpty() }
        }
        rows.forEach { row ->
            // A row is itself for as long as its front-most layer is in it.
            key(row.minOf { it.id }) {
                LayerRow(
                    project, row, ids, store, vm, playhead, mediaVersion, view, snap, endDrag ?: len,
                    onHold = { on -> heldRows = if (on) rows.map { r -> r.map { it.id } } else null },
                    onSlide = { by -> window = view.value.slid(by) },
                )
            }
            // The selected layer's keyframes: every moment, then one lane per property it keys.
            row.firstOrNull { it.id == ids.singleOrNull() }?.takeIf(com.insula.gramtools.core.editing.KeyframeEdits::hasKeyframes)?.let { n ->
                (listOf<KeyedProperty?>(null) + com.insula.gramtools.core.editing.KeyframeEdits.keyed(n)).forEach { prop ->
                    KeyframeLane(n, prop, len, store, vm, playhead, view, picked) { picked = it }
                }
            }
        }
        VoiceLane(project, store, vm, playhead, mediaVersion, view, voicePicked, endDrag ?: len) {
            store.setSelection(emptySet())
            onMusicPicked(false)
            vm.pickLine(null)
            vm.pickVoice(it)
        }
        SubtitleLane(project, store, vm, playhead, view, linePicked, endDrag ?: len) {
            store.setSelection(emptySet())
            onMusicPicked(false)
            vm.pickVoice(null)
            vm.pickLine(it)
        }
        MusicLane(project, store, vm, playhead, mediaVersion, view, musicPicked, endDrag ?: len) {
            store.setSelection(emptySet())
            vm.pickVoice(null)
            vm.pickLine(null)
            onMusicPicked(true)
        }
    }
    // The picked keyframe: step between keyframes, type its time, delete it, choose its ease.
    val pick = picked
    val pickedNode = pick?.let { p -> project.layers.firstOrNull { it.id == p.id } }
    if (pick != null && pickedNode != null && pick.timeMs in pick.times(pickedNode)) {
        KeyframeBar(pick, pickedNode, len, store, vm) { picked = it }
    }
} }

/** Room for the layer names on the left of every lane. */
internal val NAME_WIDTH = 84.dp

/** A track's height: room for a picture strip and words. */
internal val TRACK_HEIGHT = 40.dp

/** What a layer's bar says inside it: a text's first words, otherwise its name. */
private fun barWords(n: Node): String = when (n) {
    is com.insula.gramtools.core.model.TextNode -> n.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(40) ?: n.name
    else -> n.name
}

/** A track's options: hide, lock, mute (a video), move up or down. */
@Composable
private fun TrackMenu(open: Boolean, n: Node, store: EditorStore, onDismiss: () -> Unit) {
    androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        @Composable
        fun item(label: String, action: () -> Unit) = androidx.compose.material3.DropdownMenuItem(
            text = { Text(label) }, onClick = { action(); onDismiss() },
        )
        item(if (n.hidden) "Show" else "Hide") { store.dispatch(if (n.hidden) "Show" else "Hide", com.insula.gramtools.core.editing.Edits.setHidden(listOf(n.id), !n.hidden)) }
        item(if (n.locked) "Unlock" else "Lock") { store.dispatch(if (n.locked) "Unlock" else "Lock", com.insula.gramtools.core.editing.Edits.setLocked(listOf(n.id), !n.locked)) }
        (n as? ImageNode)?.video?.let { clip ->
            val muted = clip.silent
            item(if (muted) "Unmute" else "Mute") {
                store.dispatch(if (muted) "Unmute" else "Mute", VideoEdits.setMuted(listOf(n.id), !muted))
            }
        }
        item("Move up (in front)") { store.dispatch("Bring forward", com.insula.gramtools.core.editing.Edits.arrange(listOf(n.id), com.insula.gramtools.core.editing.Arrange.FORWARD)) }
        item("Move down (behind)") { store.dispatch("Send backward", com.insula.gramtools.core.editing.Edits.arrange(listOf(n.id), com.insula.gramtools.core.editing.Arrange.BACKWARD)) }
    }
}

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

/** Greys the space after the design's end ([endMs]) in a lane. */
internal fun DrawScope.drawPastEnd(v: TimelineWindow, endMs: Long, tint: androidx.compose.ui.graphics.Color) {
    val x = v.x(endMs, size.width).coerceAtLeast(0f)
    if (x < size.width) drawRect(tint, Offset(x, 0f), Size(size.width - x, size.height))
}

/**
 * Time marks above the lanes, closer together as you zoom in, and the design's end as a flag to
 * drag ([onEnd] while it moves, [onDone] when it's let go). At the right edge the design keeps
 * getting longer while the finger stays there, and the view goes along ([onSlide]). It snaps to
 * [snapTo]. A tap anywhere puts the playhead there ([onTap]); a slide elsewhere scrolls the tracks.
 */
@Composable
private fun Ruler(view: State<TimelineWindow>, len: Long, endDrag: Long?, onEnd: (Long) -> Unit, snapTo: List<Long>, onDone: (Boolean) -> Unit, onSlide: (Long) -> Unit, onTap: (Long) -> Unit) {
    val end by rememberUpdatedState(endDrag ?: len)
    val move by rememberUpdatedState(onEnd)
    val done by rememberUpdatedState(onDone)
    val stops by rememberUpdatedState(snapTo)
    val slideBy by rememberUpdatedState(onSlide)
    val tapped by rememberUpdatedState(onTap)
    var atEdge by remember { mutableStateOf(false) }
    LaunchedEffect(atEdge) {
        while (atEdge) {
            kotlinx.coroutines.delay(40)
            val by = view.value.spanMs / 80
            move(end + by)
            if (view.value.zoomed) slideBy(by)
        }
    }
    val flag = com.insula.gramtools.core.ui.Pop.Pink
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    Row {
        Spacer(Modifier.width(NAME_WIDTH))
        Canvas(
            Modifier.weight(1f).height(RULER_HEIGHT).clipToBounds()
                .semantics {
                    val v = view.value
                    contentDescription = "Shows ${com.insula.gramtools.core.ui.clockTime(v.startMs)} to ${com.insula.gramtools.core.ui.clockTime(v.endMs)}. Design end, ${com.insula.gramtools.core.ui.clockTime(len)}: drag to change, or use Total length."
                }
                .pointerInput(Unit) {
                    detectSideDrag(
                        takes = { o -> abs(view.value.x(end, size.width.toFloat()) - FLAG_WIDTH.toPx() / 2f - o.x) <= 32.dp.toPx() },
                        onStart = {},
                        onMove = { o ->
                            val w = size.width.toFloat()
                            atEdge = o.x >= w - 12.dp.toPx()
                            if (!atEdge) {
                                val want = view.value.ms(o.x, w)
                                val near = (view.value.spanMs * 0.02f).toLong()
                                move(stops.minByOrNull { abs(it - want) }?.takeIf { abs(it - want) <= near } ?: want)
                            }
                        },
                        onEnd = { atEdge = false; done(true) },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures { o -> tapped(view.value.ms(o.x, size.width.toFloat())) }
                },
        ) {
            val v = view.value
            val step = TimelineWindow.tickStep(v.spanMs, size.width, 56.dp.toPx())
            var t = (v.startMs / step) * step
            val flagAt = v.x(end, size.width).let { it - FLAG_WIDTH.toPx()..it }
            while (t <= v.endMs) {
                val x = v.x(t, size.width)
                drawLine(colors.outline, Offset(x, size.height - 5.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                val label = if (step % 1000L == 0L) "${t / 1000}s" else "%.${if (step == 250L) 2 else 1}fs".format(t / 1000f)
                val laid = measurer.measure(label, style)
                val tx = x + 2.dp.toPx()
                // Not half under the end's flag.
                if (tx + laid.size.width < flagAt.start || tx > flagAt.endInclusive) drawText(laid, topLeft = Offset(tx, 0f))
                t += step
            }
            drawPastEnd(v, end, colors.surfaceContainerLow.copy(alpha = 0.75f))
            // The end: a flag on a pole, big enough to take hold of.
            val ex = v.x(end, size.width)
            if (ex in -FLAG_WIDTH.toPx()..size.width + 1f) {
                val pole = 2.5.dp.toPx()
                drawRect(line, Offset(ex - pole / 2f, 0f), Size(pole, size.height))
                val box = Size(FLAG_WIDTH.toPx(), 14.dp.toPx())
                drawRoundRect(flag, Offset(ex - box.width, 0f), box, CornerRadius(3.dp.toPx()))
                drawRoundRect(line, Offset(ex - box.width, 0f), box, CornerRadius(3.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
                drawText(measurer, "End", Offset(ex - box.width + 3.dp.toPx(), 0f), style.copy(color = com.insula.gramtools.core.ui.Pop.Ink))
            }
        }
    }
}

private val RULER_HEIGHT = 26.dp
private val FLAG_WIDTH = 28.dp

/** Adds (or updates) a keyframe of the selected layer at the playhead, or removes the one there. */
@Composable
private fun KeyframeButtons(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, onPick: (PickedKey?) -> Unit) {
    val id = ids.singleOrNull() ?: return
    val node = project.layers.firstOrNull { it.id == id } ?: return
    val keyed = com.insula.gramtools.core.editing.KeyframeEdits.hasKeyframes(node)
    GtIconButton(UiR.drawable.gt_keyframe, if (keyed) "Keyframe at playhead" else "Add keyframe", {
        val t = vm.playhead.value
        store.dispatch("Keyframe", com.insula.gramtools.core.editing.KeyframeEdits.add(id, t))
        onPick(PickedKey(id, t, null))
    })
    if (playhead.value in com.insula.gramtools.core.editing.KeyframeEdits.times(node)) {
        GtIconButton(UiR.drawable.gt_keyframe_remove, "Remove keyframe here", {
            store.dispatch("Delete keyframe", com.insula.gramtools.core.editing.KeyframeEdits.remove(id, vm.playhead.value))
            onPick(null)
        })
    }
}

/** A keyframe picked in a lane: its layer, moment, and property (null: that moment in every property). */
private data class PickedKey(val id: String, val timeMs: Long, val property: KeyedProperty?) {
    fun times(n: Node): List<Long> =
        if (property == null) com.insula.gramtools.core.editing.KeyframeEdits.times(n) else com.insula.gramtools.core.editing.KeyframeEdits.times(n, property)
}

/**
 * One lane of the selected layer's keyframes as diamonds: every moment (null [property]) or one
 * property's. Tap a diamond to pick it and show that pose; drag it to move it in time (it snaps to
 * the playhead, the layer's ends and the other keyframes, and never passes a neighbour).
 */
@Composable
private fun KeyframeLane(
    n: Node,
    property: KeyedProperty?,
    len: Long,
    store: EditorStore,
    vm: EditorViewModel,
    playhead: State<Long>,
    view: State<TimelineWindow>,
    picked: PickedKey?,
    onPick: (PickedKey?) -> Unit,
) {
    val key = PickedKey(n.id, 0L, property)
    val times = key.times(n)
    val latestTimes by rememberUpdatedState(times)
    val pick by rememberUpdatedState(onPick)
    val live = LiveEdit(store, "Move keyframe")
    val colors = MaterialTheme.colorScheme
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val a = n.animation
    val layerStart = a?.startMs ?: 0L
    val layerEnd = a?.endMs ?: len
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            property?.label ?: "Keyframes", style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = colors.onSurfaceVariant, modifier = Modifier.width(NAME_WIDTH).padding(start = 10.dp),
        )
        Canvas(
            Modifier.weight(1f).height(26.dp)
                .pointerInput(n.id, property) {
                    fun nearest(x: Float): Long? = latestTimes.minByOrNull { abs(view.value.x(it, size.width.toFloat()) - x) }
                        ?.takeIf { abs(view.value.x(it, size.width.toFloat()) - x) <= 22.dp.toPx() }
                    detectTapGestures { o ->
                        val t = nearest(o.x) ?: return@detectTapGestures
                        vm.pause()
                        vm.seek(t)
                        pick(key.copy(timeMs = t))
                    }
                }
                .pointerInput(n.id, property) {
                    fun at(o: Offset): Long? = latestTimes.minByOrNull { abs(view.value.x(it, size.width.toFloat()) - o.x) }
                        ?.takeIf { abs(view.value.x(it, size.width.toFloat()) - o.x) <= 22.dp.toPx() }
                    var cur = -1L
                    var from = 0L
                    var startX = 0f
                    // A slide that doesn't begin on a diamond scrolls the tracks.
                    detectSideDrag(
                        takes = { o -> at(o)?.also { cur = it } != null },
                        onStart = { o ->
                            from = cur
                            startX = o.x
                            vm.pause()
                            pick(key.copy(timeMs = cur))
                        },
                        onEnd = { live.finish() },
                        onMove = move@{ o ->
                        val want = from + view.value.duration(o.x - startX, size.width.toFloat())
                        // Snap to the playhead, the layer's ends and the other keyframes.
                        val targets = latestTimes.filter { it != cur } + listOf(vm.playhead.value, layerStart, layerEnd)
                        val near = (view.value.spanMs * 0.02f).toLong()
                        val snapped = targets.minByOrNull { abs(it - want) }?.takeIf { abs(it - want) <= near } ?: want
                        val now = store.project.value.layers.firstOrNull { it.id == n.id } ?: return@move
                        val t = snapped.coerceIn(com.insula.gramtools.core.editing.KeyframeEdits.moveRange(now, cur, maxOf(len, cur), property))
                        if (t != cur) {
                            live.update(com.insula.gramtools.core.editing.KeyframeEdits.move(n.id, cur, t, property))
                            cur = t
                            pick(key.copy(timeMs = t))
                            vm.seek(t)
                        }
                        },
                    )
                },
        ) {
            val w = size.width
            val v = view.value
            val mid = size.height / 2f
            drawLine(colors.outlineVariant, Offset(0f, mid), Offset(w, mid), strokeWidth = 1.dp.toPx())
            val r = 7.dp.toPx()
            times.forEach { t ->
                val x = v.x(t, w)
                if (x < -r || x > w + r) return@forEach
                val isPicked = picked != null && picked.id == n.id && picked.property == property && picked.timeMs == t
                val atPlayhead = t == playhead.value
                val rr = if (isPicked) r * 1.3f else r
                val diamond = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x, mid - rr)
                    lineTo(x + rr, mid)
                    lineTo(x, mid + rr)
                    lineTo(x - rr, mid)
                    close()
                }
                val fill = when {
                    isPicked -> com.insula.gramtools.core.ui.Pop.Pink
                    atPlayhead -> line
                    else -> com.insula.gramtools.core.ui.Pop.Butter
                }
                drawPath(diamond, fill)
                drawPath(diamond, line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
            }
            val px = v.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** The picked keyframe's controls: previous / next, its time, delete, and its ease. */
@Composable
private fun KeyframeBar(pick: PickedKey, n: Node, len: Long, store: EditorStore, vm: EditorViewModel, onPick: (PickedKey?) -> Unit) {
    val times = pick.times(n)
    val i = times.indexOf(pick.timeMs)
    fun go(t: Long) {
        vm.pause()
        vm.seek(t)
        onPick(pick.copy(timeMs = t))
    }
    val ease = com.insula.gramtools.core.editing.KeyframeEdits.easingAt(n, pick.timeMs, pick.property)
    com.insula.gramtools.core.ui.PopCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                "Keyframe ${i + 1} of ${times.size}" + (pick.property?.let { " \u00b7 ${it.label}" } ?: " \u00b7 all properties"),
                style = MaterialTheme.typography.labelLarge,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                GtIconButton(UiR.drawable.gt_chevron_left, "Previous keyframe", { times.getOrNull(i - 1)?.let(::go) }, enabled = i > 0)
                com.insula.gramtools.core.ui.NumberField(
                    "Time (s)", pick.timeMs / 1000f,
                    { s ->
                        val range = com.insula.gramtools.core.editing.KeyframeEdits.moveRange(n, pick.timeMs, maxOf(len, pick.timeMs), pick.property)
                        val t = (s * 1000f).toLong().coerceIn(range)
                        store.dispatch("Move keyframe", com.insula.gramtools.core.editing.KeyframeEdits.move(n.id, pick.timeMs, t, pick.property))
                        go(t)
                    },
                    Modifier.width(110.dp), decimals = 2,
                )
                GtIconButton(UiR.drawable.gt_chevron_right, "Next keyframe", { times.getOrNull(i + 1)?.let(::go) }, enabled = i < times.lastIndex)
                GtIconButton(UiR.drawable.gt_delete, "Delete keyframe", {
                    store.dispatch("Delete keyframe", com.insula.gramtools.core.editing.KeyframeEdits.remove(n.id, pick.timeMs, pick.property))
                    onPick(null)
                })
            }
            Text(
                if (i == times.lastIndex) "Ease (used when a keyframe follows)" else "Ease to the next keyframe",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EASES.forEach { (e, name) ->
                    androidx.compose.material3.FilterChip(
                        selected = ease == e,
                        onClick = { store.dispatch("Ease", com.insula.gramtools.core.editing.KeyframeEdits.setEasing(n.id, pick.timeMs, e, pick.property)) },
                        label = { Text(name) },
                        leadingIcon = { EaseCurve(e) },
                    )
                }
            }
        }
    }
}

private val EASES = listOf(
    Easing.LINEAR to "Linear", Easing.SMOOTH to "Smooth", Easing.EASE_IN to "Ease in", Easing.EASE_OUT to "Ease out",
    Easing.EASE_IN_OUT to "In & out", Easing.HOLD to "Hold", Easing.SPRING to "Spring", Easing.BACK_OUT to "Overshoot",
)

/** A small drawing of an ease: how the value travels from one keyframe to the next. */
@Composable
private fun EaseCurve(e: Easing) {
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.width(22.dp).height(16.dp)) {
        val path = androidx.compose.ui.graphics.Path()
        val steps = 24
        for (k in 0..steps) {
            val x = k / steps.toFloat()
            // Hold jumps at the end: drawn as flat, then up.
            val y = if (e == Easing.HOLD) (if (k == steps) 1f else 0f) else e.transform(x)
            val px = x * size.width
            val py = size.height * (0.85f - 0.7f * y)
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
    }
}

private typealias Grip = TimelineEdits.Grip

/** What a row of several photos and clips is called. */
private fun rowName(row: List<Node>): String {
    val clips = row.count { (it as? ImageNode)?.isVideo == true }
    return (if (clips == 0) "Photos" else if (clips == row.size) "Clips" else "Photos and clips") + " (${row.size})"
}

/**
 * One row of the timeline: a layer's bar, or several photos and clips that follow one another. Tap a
 * bar to select its layer; the selected one's ends can be dragged; any bar moves in time once it's
 * held. A slide that isn't one of these scrolls the tracks. [onHold] says when a bar is held and let
 * go; near either edge, a held bar slides the view along ([onSlide]).
 */
@Composable
private fun LayerRow(
    project: Project, row: List<Node>, ids: List<String>, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, mediaVersion: Int,
    view: State<TimelineWindow>, snapOn: Boolean, shownEnd: Long, onHold: (Boolean) -> Unit, onSlide: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val measurer = rememberTextMeasurer()
    val inside = MaterialTheme.typography.labelSmall.copy(color = com.insula.gramtools.core.ui.Pop.Ink)
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(project)
    val bars by rememberUpdatedState(row)
    val picked by rememberUpdatedState(ids.singleOrNull())
    val snapping by rememberUpdatedState(snapOn)
    val held by rememberUpdatedState(onHold)
    val slideBy by rememberUpdatedState(onSlide)
    val live = LiveEdit(store, "Time on screen")
    val trimLive = LiveEdit(store, "Trim clip")
    var menuFor by remember { mutableStateOf<String?>(null) }
    fun startOf(n: Node) = n.animation?.startMs ?: 0L
    /** The layer the row's name stands for: the selected one, else the one at the playhead. */
    fun about(): Node = bars.firstOrNull { it.id == picked } ?: bars.lastOrNull { startOf(it) <= vm.playhead.value } ?: bars.first()

    /** [ms] where it snaps to: the playhead, the design's ends, or another layer's ([except] the one being dragged, and those from [untilMs] on). */
    fun snapped(ms: Long, except: String, untilMs: Long = Long.MAX_VALUE): Long {
        if (!snapping) return ms
        val p = latest
        val targets = p.layers.filter { it.id != except && startOf(it) < untilMs }.flatMap { o -> listOfNotNull(o.animation?.startMs, o.animation?.endMs) } +
            com.insula.gramtools.core.editing.MusicEdits.beats(p) + listOf(0L, p.timeline.durationMs, vm.playhead.value)
        val near = (view.value.spanMs * 0.02f).toLong()
        return targets.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= near } ?: ms
    }
    // A held bar: which, where it was, where on it the finger is, and where the finger is now.
    var moving by remember { mutableStateOf<HeldBar?>(null) }
    var finger by remember { mutableFloatStateOf(0f) }
    var laneWidth by remember { mutableIntStateOf(1) }
    fun place() {
        val m = moving ?: return
        val l = latest.timeline.durationMs
        val by = view.value.ms(finger, laneWidth.toFloat()) - m.graspMs - m.startMs
        val (s, e) = TimelineEdits.dragged(Grip.MOVE, m.startMs, m.endMs, by, l) { snapped(it, m.id) }
        live.update(AnimationEdits.setWindow(m.id, s, if (e >= l) null else e))
    }
    val edge = with(LocalDensity.current) { 28.dp.toPx() }
    val toward = if (moving == null) 0 else if (finger < edge) -1 else if (finger > laneWidth - edge) 1 else 0
    LaunchedEffect(toward) {
        while (toward != 0) {
            kotlinx.coroutines.delay(30)
            slideBy(toward * view.value.spanMs / 60)
            place()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The row's name: tap to select the layer, long-press for Hide, Lock, Mute, Move up or down.
        androidx.compose.foundation.layout.Box(Modifier.width(NAME_WIDTH)) {
            val only = row.singleOrNull()
            val selected = row.any { it.id in ids }
            Text(
                if (only == null) rowName(row) else (if (only.hidden) "\u25cc " else "") + (if (only.locked) "\u2022 " else "") + only.name,
                style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = when {
                    selected -> colors.primary
                    row.all { it.hidden } -> colors.onSurfaceVariant
                    else -> colors.onSurface
                },
                modifier = Modifier.fillMaxWidth().combinedClickable(
                    onClickLabel = "Select", onLongClickLabel = "Track options",
                    onLongClick = { about().let { store.setSelection(setOf(it.id)); menuFor = it.id } },
                    onClick = { store.setSelection(setOf(about().id)) },
                ).padding(end = 4.dp),
            )
            row.firstOrNull { it.id == menuFor }?.let { TrackMenu(true, it, store) { menuFor = null } }
        }
        Canvas(
            Modifier.weight(1f).height(TRACK_HEIGHT).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .onSizeChanged { laneWidth = it.width.coerceAtLeast(1) }
                .semantics { contentDescription = "Track: " + (row.singleOrNull()?.name ?: rowName(row)) }
                .pointerInput(Unit) {
                    /** The bar at [x]; where two share a moment, the later one, which is drawn over the other. */
                    fun at(x: Float): Node? {
                        val t = view.value.ms(x, size.width.toFloat())
                        return bars.lastOrNull { t >= startOf(it) && t < TimelineEdits.endOf(latest, it) }
                    }
                    detectTapGestures { o -> (at(o.x) ?: bars.singleOrNull())?.let { store.setSelection(setOf(it.id)) } }
                }
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { o ->
                            val t = view.value.ms(o.x, size.width.toFloat())
                            val n = bars.lastOrNull { t >= startOf(it) && t < TimelineEdits.endOf(latest, it) }
                            // A locked layer stays where it is in time too.
                            if (n != null && !n.locked) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.pause()
                                store.setSelection(setOf(n.id))
                                held(true)
                                finger = o.x
                                moving = HeldBar(n.id, startOf(n), TimelineEdits.endOf(latest, n), t - startOf(n))
                            }
                        },
                        onDragEnd = { if (moving != null) { moving = null; live.finish(); held(false) } },
                        onDragCancel = { if (moving != null) { moving = null; live.finish(); held(false) } },
                    ) { change, _ ->
                        if (moving != null) {
                            change.consume()
                            finger = change.position.x
                            place()
                        }
                    }
                }
                .pointerInput(Unit) {
                    var grip = Grip.START
                    var node: Node? = null
                    var s0 = 0L
                    var e0 = 0L
                    var startX = 0f
                    detectSideDrag(
                        // Only the selected bar's ends: any other slide scrolls the tracks.
                        takes = takes@{ o ->
                            val n = bars.firstOrNull { it.id == picked && !it.locked } ?: return@takes false
                            val w = size.width.toFloat()
                            val sx = view.value.x(startOf(n), w)
                            val ex = view.value.x(TimelineEdits.endOf(latest, n), w)
                            // Reaches a little past the ends; inside, no more than a third of a short bar.
                            val out = 16.dp.toPx()
                            val within = minOf(24.dp.toPx(), (ex - sx) / 3f)
                            grip = if (o.x in sx - out..sx + within) Grip.START else if (o.x in ex - within..ex + out) Grip.END else return@takes false
                            node = n
                            true
                        },
                        onStart = { o ->
                            vm.pause()
                            held(true)
                            startX = o.x
                            node?.let { s0 = startOf(it); e0 = TimelineEdits.endOf(latest, it) }
                        },
                        onEnd = { live.finish(); trimLive.finish(); held(false) },
                        onMove = move@{ o ->
                            val n = node ?: return@move
                            val by = view.value.duration(o.x - startX, size.width.toFloat())
                            // A video's ends trim its clip, so the pictures stay at their moments.
                            if (n is ImageNode && n.isVideo) {
                                trimLive.update(if (grip == Grip.START) VideoEdits.trimHead(n, snapped(s0 + by, n.id)) else VideoEdits.trimTail(n, snapped(e0 + by, n.id)))
                                return@move
                            }
                            // In a shared row the photos after it move along, so there's no gap and none is covered.
                            if (grip == Grip.END && bars.size > 1) {
                                val e = snapped(e0 + by, n.id, untilMs = s0 + 1L).coerceIn(s0 + VideoEdits.MIN_PART_MS, AnimationEdits.MAX_LENGTH_MS)
                                live.update(com.insula.gramtools.core.editing.ClipRuns.setLength(n.id, e - s0))
                                return@move
                            }
                            val l = latest.timeline.durationMs
                            val (s, e) = TimelineEdits.dragged(grip, s0, e0, by, l) { snapped(it, n.id) }
                            live.update(AnimationEdits.setWindow(n.id, s, if (e >= l) null else e))
                        },
                    )
                },
        ) {
            val w = size.width
            val v = view.value
            // The selected one last, so all of it shows where it shares a moment with the next.
            row.sortedBy { it.id in ids }.forEach { n ->
                val a = n.animation
                val start = startOf(n)
                val end = TimelineEdits.endOf(project, n)
                val selected = n.id in ids
                val x0 = v.x(start, w)
                val x1 = v.x(end, w)
                if (x1 < 0f || x0 > w) return@forEach
                // The bar covers what's under it in a shared row.
                if (row.size > 1) drawRoundRect(colors.surfaceContainerHigh, Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
                val asset = (n as? ImageNode)?.let { project.assets[it.assetId] }
                val clip = (n as? ImageNode)?.video
                // A video shows a strip of its frames inside its bar, a photo its picture.
                val strip = if (mediaVersion < 0 || asset == null || clip == null) null
                else vm.clipFrames.strip(asset, STRIP_FRAMES)?.let { ClipStrip(it, clip, asset.durationMs.coerceAtLeast(1L)) }
                val photo = if (mediaVersion < 0 || asset == null || clip != null) null else vm.clipFrames.photo(asset)
                // Pastel Pop: the selected layer lilac and outlined, the others sky; In and Out stronger.
                val barColor = if (selected) com.insula.gramtools.core.ui.Pop.Lilac else com.insula.gramtools.core.ui.Pop.Sky
                drawRoundRect(barColor.copy(alpha = if (n.locked) 0.25f else 0.55f), Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
                strip?.let { drawClipStrip(it, start, end, v, if (n.locked || n.hidden) 0.4f else 0.85f) }
                photo?.let { drawPhotoStrip(it, x0, x1, if (n.locked || n.hidden) 0.4f else 0.85f) }
                // What it is, inside its bar: the text's first words, or the layer's name.
                if (strip == null && photo == null && x1 - x0 > 24.dp.toPx()) {
                    val left = x0.coerceAtLeast(0f) + 6.dp.toPx()
                    val room = (x1.coerceAtMost(w) - left - 6.dp.toPx()).toInt()
                    if (room > 12) {
                        val layout = measurer.measure(
                            barWords(n), inside, overflow = TextOverflow.Ellipsis, maxLines = 1,
                            constraints = androidx.compose.ui.unit.Constraints(maxWidth = room),
                        )
                        drawText(layout, topLeft = Offset(left, (size.height - layout.size.height) / 2f))
                    }
                }
                if (selected) {
                    drawRoundRect(
                        line, Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()),
                    )
                } else if (row.size > 1) {
                    // Where it takes over from the one before.
                    drawRect(colors.surfaceContainerLow, Offset(x0, 3.dp.toPx()), Size(1.5.dp.toPx(), size.height - 6.dp.toPx()))
                }
                // Hidden or locked: hatched over, so it reads as off (hidden) or not to be moved (locked).
                if (n.hidden || n.locked) {
                    var hx = x0
                    while (hx < x1) {
                        drawLine(colors.onSurfaceVariant.copy(alpha = 0.35f), Offset(hx, size.height), Offset(hx + size.height, 0f), strokeWidth = 1.dp.toPx())
                        hx += 8.dp.toPx()
                    }
                }
                // In and Out: the stronger parts at the ends, with a picture under them still showing.
                val motion = if (strip == null && photo == null) barColor else barColor.copy(alpha = 0.6f)
                a?.enter?.let { m ->
                    val ix0 = v.x(start + m.delayMs, w)
                    val ix1 = v.x((start + m.delayMs + m.durationMs).coerceAtMost(end), w)
                    drawRoundRect(motion, Offset(ix0, 3.dp.toPx()), Size((ix1 - ix0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
                }
                a?.exit?.let { m ->
                    val ox1 = v.x(end - m.delayMs, w)
                    val ox0 = v.x((end - m.delayMs - m.durationMs).coerceAtLeast(start), w)
                    drawRoundRect(motion, Offset(ox0, 3.dp.toPx()), Size((ox1 - ox0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
                }
                // A transition: a bow tie over the time it takes to come in.
                (n as? ImageNode)?.transition?.takeIf { com.insula.gramtools.core.model.Transitions.before(project, n.id) != null }?.let { t ->
                    val tx = maxOf(v.x((start + t.durationMs).coerceAtMost(end), w), x0 + 12.dp.toPx())
                    val top = 5.dp.toPx()
                    val bow = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x0, top); lineTo(tx, size.height - top); lineTo(tx, top); lineTo(x0, size.height - top); close()
                    }
                    drawPath(bow, com.insula.gramtools.core.ui.Pop.Butter)
                    drawPath(bow, line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
                }
                // Grips at both ends of the selected one, which are what can be dragged (a locked layer has none).
                if (!n.locked && selected) {
                    drawRoundRect(line, Offset(x0, 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
                    drawRoundRect(line, Offset(x1 - 3.dp.toPx(), 5.dp.toPx()), Size(3.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
                }
                // Keyframes as small butter dots (the selected layer's are edited in the lanes below).
                com.insula.gramtools.core.editing.KeyframeEdits.times(n).forEach { t ->
                    drawCircle(com.insula.gramtools.core.ui.Pop.Butter, 4.dp.toPx(), Offset(v.x(t, w), size.height / 2f))
                    drawCircle(line, 4.dp.toPx(), Offset(v.x(t, w), size.height / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
                }
            }
            drawPastEnd(v, shownEnd, colors.surfaceContainerLow.copy(alpha = 0.75f))
            val px = v.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** A bar being moved: its layer, its time when it was held, and how far into it the finger is. */
private data class HeldBar(val id: String, val startMs: Long, val endMs: Long, val graspMs: Long)

/** A photo's picture across its bar ([x0] to [x1]), over and over: each tile its middle, as tall as the bar. */
private fun DrawScope.drawPhotoStrip(photo: Bitmap, x0: Float, x1: Float, alpha: Float) {
    val top = 3.dp.toPx()
    val side = (size.height - 2 * top).toInt().coerceAtLeast(1)
    val cut = minOf(photo.width, photo.height)
    val from = IntOffset((photo.width - cut) / 2, (photo.height - cut) / 2)
    val image = photo.asImageBitmap()
    clipRect(left = x0.coerceAtLeast(0f), right = x1.coerceAtMost(size.width)) {
        var i = ((0f - x0) / side).toInt().coerceAtLeast(0)
        while (x0 + i * side < minOf(x1, size.width)) {
            drawImage(
                image, srcOffset = from, srcSize = IntSize(cut, cut),
                dstOffset = IntOffset((x0 + i * side).toInt(), top.toInt()), dstSize = IntSize(side, side), alpha = alpha,
            )
            i++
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
private fun DrawScope.drawClipStrip(strip: ClipStrip, start: Long, end: Long, v: TimelineWindow, alpha: Float) {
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
                dstOffset = IntOffset(tx.toInt(), top.toInt()), dstSize = IntSize(tile.toInt() + 1, fh.toInt()), alpha = alpha,
            )
            i++
        }
    }
}

/**
 * The music: its time on the design with the song's waveform; hold it, then drag, to move where the
 * music starts, long-press its name to mute or remove it. Muted music is drawn faint.
 */
@Composable
private fun MusicLane(project: Project, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, mediaVersion: Int, view: State<TimelineWindow>, picked: Boolean, shownEnd: Long, onPick: () -> Unit) {
    val track = project.audio.firstOrNull() ?: return
    val song = project.assets[track.assetId] ?: return
    val len = project.timeline.durationMs.coerceAtLeast(1L)
    val colors = MaterialTheme.colorScheme
    val peaks = if (mediaVersion >= 0) vm.clipFrames.waveform(song) else null
    val latest by rememberUpdatedState(track)
    val live = LiveEdit(store, "Music start")
    val haptics = LocalHapticFeedback.current
    val beats = remember(track, project.timeline.durationMs) { com.insula.gramtools.core.editing.MusicEdits.beats(project) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        var menu by remember { mutableStateOf(false) }
        androidx.compose.foundation.layout.Box(Modifier.width(NAME_WIDTH)) {
            Text(
                if (track.silent) "\u266a Music (off)" else "\u266a Music", style = MaterialTheme.typography.labelMedium,
                color = if (picked) colors.primary else if (track.silent) colors.onSurfaceVariant else colors.onSurface,
                modifier = Modifier.fillMaxWidth().combinedClickable(
                    onClickLabel = "Select the music", onLongClickLabel = "Music options",
                    onLongClick = { menu = true }, onClick = onPick,
                ),
            )
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(if (track.silent) "Unmute" else "Mute") },
                    onClick = {
                        menu = false
                        store.dispatch(if (track.silent) "Unmute music" else "Mute music", com.insula.gramtools.core.editing.MusicEdits.setMuted(!track.silent))
                    },
                )
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Remove") },
                    onClick = {
                        menu = false
                        vm.pause()
                        store.dispatch("Remove music", com.insula.gramtools.core.editing.MusicEdits.remove)
                    },
                )
            }
        }
        Canvas(
            Modifier.weight(1f).height(TRACK_HEIGHT).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(track.id) { detectTapGestures { onPick() } }
                .pointerInput(track.id) {
                    var start0 = 0L
                    var moved = 0f
                    // Held first: a plain slide scrolls the tracks.
                    detectDragGesturesAfterLongPress(
                        onDragStart = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.pause(); onPick(); start0 = latest.startMs; moved = 0f },
                        onDragEnd = { live.finish() },
                        onDragCancel = { live.finish() },
                    ) { change, by ->
                        change.consume()
                        moved += by.x
                        val ms = (start0 + view.value.duration(moved, size.width.toFloat())).coerceIn(0L, len - 100L)
                        live.update(com.insula.gramtools.core.editing.MusicEdits.change { it.copy(startMs = ms) })
                    }
                },
        ) {
            val w = size.width
            val v = view.value
            val x0 = v.x(track.startMs, w)
            val x1 = v.x((track.startMs + track.playMs(song.durationMs)).coerceAtMost(len), w)
            drawRoundRect(com.insula.gramtools.core.ui.Pop.Mint.copy(alpha = if (track.silent) 0.2f else 0.6f), Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()))
            if (picked) {
                drawRoundRect(
                    com.insula.gramtools.core.ui.Pop.Ink, Offset(x0, 3.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), size.height - 6.dp.toPx()), CornerRadius(4.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                )
            }
            peaks?.let { p ->
                // The used part of the song's waveform across the bar.
                val from = track.trimStartMs.toFloat() / song.durationMs
                val span = track.playMs(song.durationMs).toFloat() / song.durationMs
                val bars = ((x1 - x0) / 3.dp.toPx()).toInt().coerceAtLeast(1)
                for (i in 0 until bars) {
                    val f = from + span * (i + 0.5f) / bars
                    val v = p[(f * p.size).toInt().coerceIn(0, p.size - 1)].coerceIn(0.05f, 1f)
                    val h = v * (size.height - 8.dp.toPx())
                    drawRect(com.insula.gramtools.core.ui.Pop.Ink.copy(alpha = if (track.silent) 0.25f else 0.7f), Offset(x0 + i * 3.dp.toPx(), (size.height - h) / 2f), Size(2.dp.toPx(), h))
                }
            }
            // Its beats, as marks along the top; only every other or fourth when they'd run into each other.
            if (beats.size > 1) {
                val apart = (v.x(beats.last(), w) - v.x(beats.first(), w)) / (beats.size - 1)
                val every = if (apart >= 5.dp.toPx()) 1 else if (apart >= 2.5f.dp.toPx()) 2 else 4
                for (i in beats.indices step every) {
                    val x = v.x(beats[i], w)
                    if (x in 0f..w) drawLine(com.insula.gramtools.core.ui.Pop.Ink, Offset(x, 3.dp.toPx()), Offset(x, 10.dp.toPx()), strokeWidth = 2.dp.toPx())
                }
            }
            drawPastEnd(v, shownEnd, colors.surfaceContainerLow.copy(alpha = 0.75f))
            val px = v.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}
