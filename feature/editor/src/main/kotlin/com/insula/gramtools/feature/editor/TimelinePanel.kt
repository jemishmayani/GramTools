package com.insula.gramtools.feature.editor

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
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
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.detectSideDrag
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The Timeline view's tracks, like a phone video editor. The playhead is a line in the middle, and
 * the tracks slide under it: a finger sliding sideways goes through the design and never changes
 * anything by itself. All of the design is always shown small above them ([DesignMap]): tap or slide
 * there to go anywhere. Below, within a thumb's reach: Play, a frame back or on (hold to keep
 * going), the edit points, and closer or further out (or pinch the tracks).
 *
 * Layers are in rows, front-most first, with the music at the bottom; photos and clips that follow
 * one another share a row. Tap a bar to select its layer, then drag its ends to trim it (a video's
 * clip trims with it). Hold a bar, then drag: in a shared row it goes to another place among the
 * others, elsewhere it moves in time. Bars snap to the playhead and to each other while [Snap] is on.
 * Drag the flag at the design's end to make it longer or shorter. Hold a row's mark for Hide, Lock,
 * Mute, Move up or down. The selected layer's keyframes get their own lanes of diamonds.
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
) {
    // Only a change from tall to short is told on: while a panel glides under it, its height changes on
    // every frame, and working the tracks out again each time would make that stutter.
    var short by remember { mutableStateOf(false) }
    val tall = with(androidx.compose.ui.platform.LocalDensity.current) { 270.dp.roundToPx() }
    Box(Modifier.layout { m, c ->
        short = c.maxHeight < tall
        val p = m.measure(c)
        layout(p.width, p.height) { p.place(0, 0) }
    }) {
    // With a panel open under it there's little room, and it goes to the tracks: Play moves up beside the time.
    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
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
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val lenState = rememberUpdatedState(len)
    // While the end marker is dragged: where it is now (the design changes when it's let go).
    var endDrag by remember { mutableStateOf<Long?>(null) }
    // How much of the design the tracks show. One of many short bars opens close enough to read them.
    var span by rememberSaveable {
        val shortest = project.layers.filter { it.animation != null }.minOfOrNull { TimelineEdits.endOf(project, it) - (it.animation?.startMs ?: 0L) }
        mutableLongStateOf(TimelineWindow.opening(len, shortest))
    }
    // The tracks stay with the playhead, but for a moment: while something on them is dragged, or
    // while they glide to another moment, they're where this says.
    var held by remember { mutableStateOf<TimelineWindow?>(null) }
    var slidWhileHeld by remember { mutableStateOf(false) }
    val view = remember { derivedStateOf { held ?: TimelineWindow.around(playhead.value, span) } }
    var gliding by remember { mutableStateOf<Job?>(null) }
    fun letGo() {
        gliding?.cancel()
        gliding = null
        held = null
    }
    /** The tracks glide from where they are to the playhead. */
    fun glideFrom(from: TimelineWindow) {
        gliding?.cancel()
        held = from
        gliding = scope.launch {
            animate(0f, 1f, animationSpec = tween(180)) { f, _ ->
                held = TimelineWindow.around(from.middleMs + ((playhead.value - from.middleMs) * f).toLong(), span)
            }
            held = null
        }
    }
    /** The playhead goes to [t], and the tracks glide along. */
    fun jump(t: Long) {
        vm.pause()
        val from = view.value
        vm.seek(t)
        glideFrom(from)
    }
    /** Something on the tracks is taken hold of: they stay where they are, whatever the playhead does. */
    fun hold() {
        val now = view.value
        gliding?.cancel()
        held = now
        slidWhileHeld = false
    }
    /** Near an edge, what's held takes the tracks along. */
    fun carry(by: Long) {
        held = (held ?: view.value).slid(by, maxOf(lenState.value, endDrag ?: 0L))
        slidWhileHeld = true
    }
    /** It's let go: where the tracks were taken to is the moment shown; otherwise they go back to the playhead. */
    fun release() {
        val at = held ?: return
        if (slidWhileHeld) vm.seek(at.middleMs)
        glideFrom(at)
    }
    fun zoom(by: Float, smooth: Boolean = false) {
        val to = TimelineWindow.zoomed(span, by, lenState.value)
        if (!smooth) span = to
        else scope.launch { animate(span.toFloat(), to.toFloat(), animationSpec = tween(180)) { s, _ -> span = s.toLong() } }
    }
    var tracksWidth by remember { mutableIntStateOf(0) }
    val nameWidth = with(LocalDensity.current) { NAME_WIDTH.toPx() }
    val points = remember(project) { TimelineEdits.editPoints(project) }
    val marks by rememberUpdatedState(points)
    // What's left of a slide too small for a whole millisecond, for the next one.
    var rest by remember { mutableFloatStateOf(0f) }
    val sliding = remember { MutableInteractionSource() }
    val slide = rememberScrollableState { dx ->
        // Playing goes on until a finger slides the tracks (below), which pauses it first.
        if (vm.playing.value) return@rememberScrollableState 0f
        val lane = (tracksWidth - nameWidth).coerceAtLeast(1f)
        val want = rest - dx / lane * span
        val was = playhead.value
        val to = (was + want.toLong()).coerceIn(0L, lenState.value)
        val moved = to != was || abs(want) < 1f
        rest = if (moved) want - want.toLong() else 0f
        if (to != was) {
            letGo()
            vm.seek(to)
            // A light tick as an edit point goes by.
            if (marks.any { it != was && it in minOf(was, to)..maxOf(was, to) }) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        // At either end it lets go, so a flung slide stops there.
        if (moved) dx else 0f
    }
    LaunchedEffect(sliding) { sliding.interactions.collect { if (it is DragInteraction.Start) { vm.pause(); rest = 0f } } }
    LaunchedEffect(playing) { if (playing) { slide.stopScroll(MutatePriority.PreventUserInput); letGo() } }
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
    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (short) com.insula.gramtools.core.ui.PlayButton(playing, vm::togglePlay, Modifier.padding(start = 2.dp, end = 8.dp), size = 38.dp)
        PlayheadTime(playhead, playing)
        // The design's total length: tap to set it.
        com.insula.gramtools.core.ui.PopChip("${com.insula.gramtools.core.ui.clockTime(len)} total", onTotal, color = com.insula.gramtools.core.ui.Pop.Butter)
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            com.insula.gramtools.core.ui.GtToggleButton(UiR.drawable.gt_magnet, "Snap", snap, onCheckedChange = { snap = it })
            com.insula.gramtools.core.ui.GtToggleButton(UiR.drawable.gt_ripple, "Ripple", ripple, onCheckedChange = onRipple)
            KeyframeButtons(project, ids, store, vm, playhead) { picked = it }
        }
    }
    // Redraw when picture strips and waveforms arrive.
    val mediaVersion by vm.clipFrames.version.collectAsStateWithLifecycle()
    if (!short) DesignMap(project, vm, playhead, view, mediaVersion, onSeek = { letGo(); vm.pause(); vm.seek(it) }, onTap = ::jump)
    onTipSeen?.takeIf { !short }?.let {
        com.insula.gramtools.core.ui.TipCard(
            "Slide the tracks to go through your design. Tap a bar, then drag its ends to trim. Hold a photo, then drag it to another place.",
            onDismiss = it, modifier = Modifier.padding(top = 4.dp),
        )
    }
    val needle = colors.onSurface
    val halo = colors.surfaceContainerLow
    // One bar per layer, front-most first, like the Layers list; the music lane at the bottom.
    Column(
        Modifier.weight(1f).fillMaxWidth().onSizeChanged { tracksWidth = it.width }.clipToBounds().pinchToZoom { zoom(it) }
            .scrollable(slide, Orientation.Horizontal, interactionSource = sliding)
            .drawWithContent {
                drawContent()
                // The playhead: one line over all the tracks, that stays put while they slide.
                val x = nameWidth + view.value.x(playhead.value, size.width - nameWidth)
                if (x >= nameWidth - 1f) {
                    val top = 5.dp.toPx()
                    drawLine(halo, Offset(x, top), Offset(x, size.height), strokeWidth = 5.dp.toPx())
                    drawLine(needle, Offset(x, top), Offset(x, size.height), strokeWidth = 2.5.dp.toPx())
                    drawCircle(halo, 7.dp.toPx(), Offset(x, top + 2.dp.toPx()))
                    drawCircle(needle, 5.dp.toPx(), Offset(x, top + 2.dp.toPx()))
                }
            }
            .padding(top = 4.dp),
    ) {
        Ruler(
            view, len, endDrag,
            onEnd = { t ->
                if (endDrag == null) { vm.pause(); hold() }
                endDrag = t.coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)
            },
            snapTo = { if (snap) listOf(TimelineEdits.contentEnd(project), playhead.value) + project.audio.map { TimelineEdits.musicEnd(project, it) } else emptyList() },
            onDone = { keep ->
                val t = endDrag
                if (keep && t != null && t != len) {
                    store.dispatch("Total length", TimelineEdits.setTotal(t))
                    if (playhead.value > t) vm.seek(t)
                }
                endDrag = null
                release()
            },
            onSlide = ::carry,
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
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The rows stay as they are while a bar in them is held, and settle when it's let go.
            var heldRows by remember { mutableStateOf<List<List<String>>?>(null) }
            val rows = remember(project, heldRows) {
                val kept = heldRows ?: return@remember TimelineEdits.rows(project)
                val byId = project.layers.associateBy { it.id }
                kept.map { row -> row.mapNotNull(byId::get).sortedBy { it.animation?.startMs ?: 0L } }.filter { it.isNotEmpty() }
            }
            rows.forEach { row ->
                // A row is itself for as long as its front-most layer is in it.
                key(row.minOf { it.id }) {
                    LayerRow(
                        project, row, ids, store, vm, mediaVersion, view, snap, endDrag ?: len,
                        onHold = { on ->
                            heldRows = if (on) rows.map { r -> r.map { it.id } } else null
                            if (on) hold() else release()
                        },
                        onSlide = ::carry,
                    )
                }
                // The selected layer's keyframes: every moment, then one lane per property it keys.
                row.firstOrNull { it.id == ids.singleOrNull() }?.takeIf(com.insula.gramtools.core.editing.KeyframeEdits::hasKeyframes)?.let { n ->
                    (listOf<KeyedProperty?>(null) + com.insula.gramtools.core.editing.KeyframeEdits.keyed(n)).forEach { prop ->
                        KeyframeLane(n, prop, len, store, vm, playhead, view, picked, onHold = { on -> if (on) hold() else release() }, onGo = ::jump) { picked = it }
                    }
                }
            }
            VoiceLane(project, store, vm, mediaVersion, view, voicePicked, endDrag ?: len) {
                store.setSelection(emptySet())
                onMusicPicked(false)
                vm.pickLine(null)
                vm.pickVoice(it)
            }
            SubtitleLane(project, store, vm, view, linePicked, endDrag ?: len, onGo = ::jump) {
                store.setSelection(emptySet())
                onMusicPicked(false)
                vm.pickVoice(null)
                vm.pickLine(it)
            }
            MusicLane(project, store, vm, mediaVersion, view, musicPicked, endDrag ?: len) {
                store.setSelection(emptySet())
                vm.pickVoice(null)
                vm.pickLine(null)
                onMusicPicked(true)
            }
        }
    }
    // The picked keyframe: step between keyframes, type its time, delete it, choose its ease.
    val pick = picked
    val pickedNode = pick?.let { p -> project.layers.firstOrNull { it.id == p.id } }
    if (pick != null && pickedNode != null && pick.timeMs in pick.times(pickedNode)) {
        KeyframeBar(pick, pickedNode, len, store, vm) { picked = it }
    }
    // Under the tracks, where a thumb is: Play, and small steps either side of it.
    if (!short) Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_zoom_out, "Zoom out", { zoom(0.5f, smooth = true) }, enabled = span < TimelineWindow.widest(len))
        GtIconButton(UiR.drawable.gt_skip_previous, "Previous edit point", { jump(points.lastOrNull { it < playhead.value } ?: 0L) })
        fun frame(by: Int) {
            letGo()
            vm.pause()
            vm.seek(TimelineWindow.frameStep(playhead.value, by, lenState.value))
        }
        com.insula.gramtools.core.ui.HoldButton(UiR.drawable.gt_chevron_left, "Back one frame", { frame(-1) })
        com.insula.gramtools.core.ui.PlayButton(playing, vm::togglePlay, Modifier.padding(horizontal = 4.dp))
        com.insula.gramtools.core.ui.HoldButton(UiR.drawable.gt_chevron_right, "Forward one frame", { frame(1) })
        GtIconButton(UiR.drawable.gt_skip_next, "Next edit point", { jump(points.firstOrNull { it > playhead.value } ?: len) })
        GtIconButton(UiR.drawable.gt_zoom_in, "Zoom in", { zoom(2f, smooth = true) }, enabled = span > TimelineWindow.MIN_SPAN_MS)
    }
} } }

/** The moment shown. Tenths while it plays, so it can be read; hundredths when it's still, so a single frame shows. */
@Composable
private fun PlayheadTime(playhead: State<Long>, playing: Boolean) {
    val words by remember(playing) {
        derivedStateOf { if (playing) com.insula.gramtools.core.ui.clockTime(playhead.value) else com.insula.gramtools.core.ui.clockTimeFine(playhead.value) }
    }
    com.insula.gramtools.core.ui.SteadyTime(words, MaterialTheme.typography.titleMedium, Modifier.width(76.dp).padding(start = 4.dp))
}

/**
 * All of the design, small: its photos and clips in turn (or its layers as lines), the music under
 * them, a frame around what the tracks show and the playhead. Tap it or slide along it to go anywhere.
 */
@Composable
private fun DesignMap(project: Project, vm: EditorViewModel, playhead: State<Long>, view: State<TimelineWindow>, mediaVersion: Int, onSeek: (Long) -> Unit, onTap: (Long) -> Unit) {
    val len by rememberUpdatedState(project.timeline.durationMs.coerceAtLeast(1L))
    val seek by rememberUpdatedState(onSeek)
    val tapped by rememberUpdatedState(onTap)
    val colors = MaterialTheme.colorScheme
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val rows = remember(project) { TimelineEdits.rows(project) }
    // The photos and clips it's made of, when it is; otherwise its layers.
    val main = rows.filter { row -> row.all { it is ImageNode } }.maxByOrNull { it.size }?.takeIf { it.size > 1 }
    Canvas(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).height(34.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHigh)
            .semantics { contentDescription = "The whole design: tap or slide to go anywhere in it" }
            .pointerInput(Unit) {
                fun at(o: Offset) = (o.x / size.width * len).toLong().coerceIn(0L, len)
                detectSideDrag(onStart = { seek(at(it)) }, onMove = { seek(at(it)) }, onEnd = {}, onTap = { tapped(at(it)) })
            },
    ) {
        val all = TimelineWindow(0L, len)
        val music = project.audio.isNotEmpty()
        val under = if (music) 5.dp.toPx() else 0f
        if (main != null) main.forEach { n ->
            val s = n.animation?.startMs ?: 0L
            val x0 = all.x(s, size.width)
            val x1 = all.x(TimelineEdits.endOf(project, n).coerceAtMost(len), size.width)
            val image = n as ImageNode
            val asset = project.assets[image.assetId]
            val pictures = if (mediaVersion < 0 || asset == null) null else if (image.video != null) vm.clipFrames.strip(asset, STRIP_FRAMES) else vm.clipFrames.photo(asset)?.let(::listOf)
            clipRect(left = x0, right = x1, bottom = size.height - under) {
                drawRect(com.insula.gramtools.core.ui.Pop.Sky, Offset(x0, 0f), Size(x1 - x0, size.height))
                pictures?.firstOrNull()?.let { b ->
                    // The middle of the picture, over all of its time.
                    val h = size.height - under
                    val scale = maxOf((x1 - x0) / b.width, h / b.height)
                    val w = ((x1 - x0) / scale).toInt().coerceIn(1, b.width)
                    val t = (h / scale).toInt().coerceIn(1, b.height)
                    drawImage(
                        b.asImageBitmap(), srcOffset = IntOffset((b.width - w) / 2, (b.height - t) / 2), srcSize = IntSize(w, t),
                        dstOffset = IntOffset(x0.toInt(), 0), dstSize = IntSize((x1 - x0).toInt() + 1, h.toInt() + 1),
                    )
                }
                if (x0 > 0f) drawRect(colors.surfaceContainerLow, Offset(x0, 0f), Size(1.5.dp.toPx(), size.height))
            }
        } else {
            val shown = rows.take(5)
            val each = (size.height - under) / shown.size.coerceAtLeast(1)
            shown.forEachIndexed { i, row ->
                row.forEach { n ->
                    val x0 = all.x(n.animation?.startMs ?: 0L, size.width)
                    val x1 = all.x(TimelineEdits.endOf(project, n).coerceAtMost(len), size.width)
                    drawRoundRect(com.insula.gramtools.core.ui.Pop.Sky, Offset(x0, i * each + 1.dp.toPx()), Size((x1 - x0).coerceAtLeast(2f), each - 2.dp.toPx()), CornerRadius(2.dp.toPx()))
                }
            }
        }
        project.audio.firstOrNull()?.let { t ->
            val x0 = all.x(t.startMs, size.width)
            val x1 = all.x(TimelineEdits.musicEnd(project, t).coerceAtMost(len), size.width)
            drawRect(com.insula.gramtools.core.ui.Pop.Mint, Offset(x0, size.height - under + 1.dp.toPx()), Size(x1 - x0, under))
        }
        // What the tracks show: the rest is dimmed.
        val v = view.value
        val vx0 = all.x(v.startMs, size.width).coerceIn(0f, size.width)
        val vx1 = all.x(v.endMs, size.width).coerceIn(0f, size.width)
        val dim = colors.surfaceContainerLow.copy(alpha = 0.55f)
        drawRect(dim, Offset.Zero, Size(vx0, size.height))
        drawRect(dim, Offset(vx1, 0f), Size(size.width - vx1, size.height))
        val edge = 2.dp.toPx()
        drawRoundRect(line, Offset(vx0 + edge / 2, edge / 2), Size((vx1 - vx0 - edge).coerceAtLeast(1f), size.height - edge), CornerRadius(7.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(width = edge))
        val x = all.x(playhead.value, size.width).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
        drawLine(colors.surfaceContainerLow, Offset(x, 0f), Offset(x, size.height), strokeWidth = 5.dp.toPx())
        drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.5.dp.toPx())
    }
}

/** Room for the rows' marks on the left of every lane. */
internal val NAME_WIDTH = 44.dp

/** A track's height: room for a picture strip and words. */
internal val TRACK_HEIGHT = 44.dp

/**
 * What a row of the tracks is, as a small mark: a picture of its kind on its color, with how many
 * share it ([count]). [name] is what a screen reader says. Tap it to select, hold it for options.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun RowMark(
    @androidx.annotation.DrawableRes icon: Int, name: String, color: androidx.compose.ui.graphics.Color, selected: Boolean, faint: Boolean = false,
    count: Int = 1, onLongClickLabel: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    androidx.compose.foundation.layout.Box(Modifier.width(NAME_WIDTH).height(TRACK_HEIGHT), contentAlignment = Alignment.CenterStart) {
        androidx.compose.foundation.layout.Box(
            Modifier.width(36.dp).height(36.dp).clip(shape)
                .background(if (selected) colors.primary else color.copy(alpha = if (faint) 0.35f else 1f))
                .then(if (selected) Modifier else Modifier.border(1.5.dp, com.insula.gramtools.core.ui.LocalPop.current.line.copy(alpha = if (faint) 0.35f else 1f), shape))
                .combinedClickable(onClickLabel = "Select", onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = onClick)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            val ink = if (selected) colors.onPrimary else com.insula.gramtools.core.ui.Pop.Ink
            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(icon), null, Modifier.width(20.dp).height(20.dp), tint = ink.copy(alpha = if (faint) 0.6f else 1f))
        }
        if (count > 1) androidx.compose.foundation.layout.Box(
            Modifier.align(Alignment.TopEnd).padding(end = 2.dp).background(com.insula.gramtools.core.ui.Pop.Ink, RoundedCornerShape(50)).padding(horizontal = 5.dp),
        ) { Text("$count", style = MaterialTheme.typography.labelSmall, color = com.insula.gramtools.core.ui.Pop.Cream) }
    }
}

/** The mark for [n]'s kind. */
private fun markOf(n: Node): Int = when (n) {
    is ImageNode -> if (n.isVideo) UiR.drawable.gt_movie else UiR.drawable.gt_photo_library
    is com.insula.gramtools.core.model.TextNode -> UiR.drawable.gt_title
    is com.insula.gramtools.core.model.CollageNode -> UiR.drawable.gt_collage
    is com.insula.gramtools.core.model.GroupNode -> UiR.drawable.gt_layers
    else -> UiR.drawable.gt_shapes
}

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

/** Two fingers anywhere on the lanes come closer or go further out, around the playhead; one finger is left to the bars. */
private fun Modifier.pinchToZoom(onZoom: (Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val by = event.calculateZoom()
                if (by != 1f) onZoom(by)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Greys the space after the design's end ([endMs]) in a lane, and leaves what's before its start empty. */
internal fun DrawScope.drawPastEnd(v: TimelineWindow, endMs: Long, tint: androidx.compose.ui.graphics.Color) {
    val before = v.x(0L, size.width)
    if (before > 0f) drawRect(tint.copy(alpha = 1f), Offset.Zero, Size(before.coerceAtMost(size.width), size.height))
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
private fun Ruler(view: State<TimelineWindow>, len: Long, endDrag: Long?, onEnd: (Long) -> Unit, snapTo: () -> List<Long>, onDone: (Boolean) -> Unit, onSlide: (Long) -> Unit, onTap: (Long) -> Unit) {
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
            slideBy(by)
        }
    }
    val flag = com.insula.gramtools.core.ui.Pop.Pink
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    Row(Modifier.padding(top = 10.dp)) {
        Spacer(Modifier.width(NAME_WIDTH))
        Canvas(
            Modifier.weight(1f).height(RULER_HEIGHT).clipToBounds()
                .semantics {
                    contentDescription = "Time marks. Design end, ${com.insula.gramtools.core.ui.clockTime(len)}: drag to change, or use Total length."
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
                                move(stops().minByOrNull { abs(it - want) }?.takeIf { abs(it - want) <= near } ?: want)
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
            // From the design's start on, one step before what's in sight.
            var t = (v.startMs / step - 1L).coerceAtLeast(0L) * step
            drawPastEnd(v, end, colors.surfaceContainerLow.copy(alpha = 0.75f))
            val flagAt = v.x(end, size.width).let { it - FLAG_WIDTH.toPx()..it }
            while (t <= v.endMs) {
                val x = v.x(t, size.width)
                drawLine(colors.outline, Offset(x, size.height - 5.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                // The same clock as the time above, with only as much of it as the marks need.
                val label = when {
                    step % 1000L == 0L -> com.insula.gramtools.core.ui.clockTime(t).substringBefore('.')
                    step == 250L -> com.insula.gramtools.core.ui.clockTimeFine(t)
                    else -> com.insula.gramtools.core.ui.clockTime(t)
                }
                val laid = measurer.measure(label, style)
                val tx = x + 4.dp.toPx()
                // Not half under the end's flag, nor cut off at the left edge.
                if (tx >= 0f && (tx + laid.size.width < flagAt.start || tx > flagAt.endInclusive)) drawText(laid, topLeft = Offset(tx, 0f))
                t += step
            }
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
    val here by remember(node) {
        val times = com.insula.gramtools.core.editing.KeyframeEdits.times(node).toSet()
        derivedStateOf { playhead.value in times }
    }
    if (here) {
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
    onHold: (Boolean) -> Unit,
    onGo: (Long) -> Unit,
    onPick: (PickedKey?) -> Unit,
) {
    val key = PickedKey(n.id, 0L, property)
    val times = key.times(n)
    val latestTimes by rememberUpdatedState(times)
    val pick by rememberUpdatedState(onPick)
    val held by rememberUpdatedState(onHold)
    val go by rememberUpdatedState(onGo)
    val live = LiveEdit(store, "Move keyframe")
    val colors = MaterialTheme.colorScheme
    val line = com.insula.gramtools.core.ui.LocalPop.current.line
    val a = n.animation
    val layerStart = a?.startMs ?: 0L
    val layerEnd = a?.endMs ?: len
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            property?.label ?: "Keys", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = colors.onSurfaceVariant, modifier = Modifier.width(NAME_WIDTH).padding(end = 2.dp),
        )
        Canvas(
            Modifier.weight(1f).height(26.dp)
                .pointerInput(n.id, property) {
                    fun nearest(x: Float): Long? = latestTimes.minByOrNull { abs(view.value.x(it, size.width.toFloat()) - x) }
                        ?.takeIf { abs(view.value.x(it, size.width.toFloat()) - x) <= 22.dp.toPx() }
                    detectTapGestures { o ->
                        val t = nearest(o.x) ?: return@detectTapGestures
                        go(t)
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
                            // The tracks stay still under the finger while the playhead goes with the diamond.
                            held(true)
                            pick(key.copy(timeMs = cur))
                        },
                        onEnd = { live.finish(); held(false) },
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
                    Choice(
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
    project: Project, row: List<Node>, ids: List<String>, store: EditorStore, vm: EditorViewModel, mediaVersion: Int,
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
    /** In a shared row, where the held one would go: to the place of the one under the finger. */
    fun spot(m: HeldBar): Int {
        val t = view.value.ms(finger, laneWidth.toFloat())
        // Over the one held, where a fade makes two share a moment, it stays.
        if (t in m.startMs..m.endMs) return bars.indexOfFirst { it.id == m.id }.coerceAtLeast(0)
        return bars.indexOfLast { startOf(it) <= t }.coerceAtLeast(0)
    }
    fun place() {
        val m = moving ?: return
        // It only goes there once it's let go.
        if (bars.size > 1) return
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
            slideBy(toward * view.value.spanMs / 150)
            place()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The row's mark: tap to select the layer, hold for Hide, Lock, Mute, Move up or down.
        androidx.compose.foundation.layout.Box {
            val only = row.singleOrNull()
            RowMark(
                if (row.all { it.hidden }) UiR.drawable.gt_visibility_off else if (row.all { it.locked }) UiR.drawable.gt_lock else markOf(only ?: row.firstOrNull { (it as? ImageNode)?.isVideo != true } ?: row.first()),
                only?.name ?: rowName(row), com.insula.gramtools.core.ui.Pop.Sky, selected = row.any { it.id in ids }, faint = row.all { it.hidden }, count = row.size,
                onLongClickLabel = "Track options",
                onLongClick = { about().let { store.setSelection(setOf(it.id)); menuFor = it.id } },
                onClick = { store.setSelection(setOf(about().id)) },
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
                        onDragEnd = {
                            moving?.let { m ->
                                val to = spot(m)
                                moving = null
                                if (bars.size > 1) store.dispatch("Move to another place", com.insula.gramtools.core.editing.ClipRuns.reorder(bars.map { it.id }, m.id, to)) else live.finish()
                                held(false)
                            }
                        },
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
            // A photo held in a shared row: where it would go, and its picture under the finger.
            moving?.takeIf { row.size > 1 }?.let { m ->
                val was = row.indexOfFirst { it.id == m.id }.takeIf { it >= 0 } ?: return@let
                val bar = row[was]
                val x0 = v.x(startOf(bar), w)
                val x1 = v.x(TimelineEdits.endOf(project, bar), w)
                drawRect(colors.surfaceContainerLow.copy(alpha = 0.6f), Offset(x0, 0f), Size(x1 - x0, size.height))
                val to = spot(m)
                if (to != was) {
                    val at = v.x(if (to < was) startOf(row[to]) else TimelineEdits.endOf(project, row[to]), w)
                    drawRoundRect(line, Offset(at - 3.dp.toPx(), 0f), Size(6.dp.toPx(), size.height), CornerRadius(3.dp.toPx()))
                }
                val side = size.height
                val left = (finger - side * 0.6f)
                val asset = (bar as? ImageNode)?.let { project.assets[it.assetId] }
                val picture = asset?.let { if (bar.video != null) vm.clipFrames.strip(it, STRIP_FRAMES)?.firstOrNull() else vm.clipFrames.photo(it) }
                drawRoundRect(com.insula.gramtools.core.ui.Pop.Lilac, Offset(left, 0f), Size(side * 1.2f, side), CornerRadius(8.dp.toPx()))
                picture?.let { drawPhotoStrip(it, left, left + side * 1.2f, 1f) }
                drawRoundRect(line, Offset(left, 1.dp.toPx()), Size(side * 1.2f, side - 2.dp.toPx()), CornerRadius(8.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
            }
            drawPastEnd(v, shownEnd, colors.surfaceContainerLow.copy(alpha = 0.75f))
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
    if (minOf(x1, size.width) <= x0.coerceAtLeast(0f)) return
    clipRect(left = x0.coerceAtLeast(0f), right = x1.coerceAtMost(size.width)) {
        // Moved as a whole, by parts of a pixel too, so the pictures don't shiver as the track slides.
        translate(left = x0) {
            var i = ((0f - x0) / side).toInt().coerceAtLeast(0)
            while (x0 + i * side < minOf(x1, size.width)) {
                drawImage(
                    image, srcOffset = from, srcSize = IntSize(cut, cut),
                    dstOffset = IntOffset(i * side, top.toInt()), dstSize = IntSize(side, side), alpha = alpha,
                )
                i++
            }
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
    val tile = (fh * first.width / first.height.coerceAtLeast(1)).coerceAtLeast(8.dp.toPx()).toInt()
    val playEnd = if (clip.loop) end else (start + clip.playMs(clipMs)).coerceAtMost(end)
    val x0 = v.x(start, size.width)
    val x1 = v.x(playEnd, size.width)
    if (minOf(x1, size.width) <= x0.coerceAtLeast(0f)) return
    clipRect(left = x0.coerceAtLeast(0f), right = x1.coerceAtMost(size.width)) { translate(left = x0) {
        // Only the tiles in view are drawn.
        var i = ((0f - x0) / tile).toInt().coerceAtLeast(0)
        while (x0 + i * tile < minOf(x1, size.width)) {
            val tx = x0 + i * tile
            val local = v.duration(tx + tile / 2f - x0, size.width)
            val src = clip.sourceAt(local, clipMs)
            val f = frames[(src * frames.size / clipMs).toInt().coerceIn(0, frames.size - 1)]
            drawImage(
                f.asImageBitmap(), srcOffset = IntOffset.Zero, srcSize = IntSize(f.width, f.height),
                dstOffset = IntOffset(i * tile, top.toInt()), dstSize = IntSize(tile, fh.toInt()), alpha = alpha,
            )
            i++
        }
    } }
}

/**
 * The music: its time on the design with the song's waveform; hold it, then drag, to move where the
 * music starts, long-press its name to mute or remove it. Muted music is drawn faint.
 */
@Composable
private fun MusicLane(project: Project, store: EditorStore, vm: EditorViewModel, mediaVersion: Int, view: State<TimelineWindow>, picked: Boolean, shownEnd: Long, onPick: () -> Unit) {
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
        androidx.compose.foundation.layout.Box {
            RowMark(
                UiR.drawable.gt_music_note, if (track.silent) "Music track (off)" else "Music track", com.insula.gramtools.core.ui.Pop.Mint, selected = picked, faint = track.silent,
                onLongClickLabel = "Music options", onLongClick = { menu = true }, onClick = onPick,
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
                val step = 3.dp.toPx()
                for (i in ((0f - x0) / step).toInt().coerceAtLeast(0) until bars) {
                    if (x0 + i * step > w) break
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
        }
    }
}
