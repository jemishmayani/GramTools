package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.SubtitleEdits
import com.insula.gramtools.core.editing.SubtitleLook
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.SubtitleLine
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.detectSideDrag
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopChip
import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.clockTime
import com.insula.gramtools.core.ui.R as UiR

/**
 * Subtitles: words pasted once become lines timed over the design; then each line's words and time,
 * tapping along to time them all, and how they look.
 */
@Composable
fun SubtitlePanel(project: Project, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val s = project.subtitles
    val tapping by vm.tapping.collectAsStateWithLifecycle()
    var pasting by rememberSaveable { mutableStateOf(false) }
    if (pasting) WordsDialog(
        title = if (s == null) "Your words" else "Change the words",
        start = s?.lines?.joinToString("\n") { it.text }.orEmpty(),
        note = if (s == null) "Paste what's said in the video. It's cut into short lines and timed for you. A subtitle file's text (.srt) keeps its own times."
        else "The lines are timed again from the start.",
        done = if (s == null) "Make subtitles" else "Use these words",
        onDismiss = { pasting = false },
    ) { words ->
        pasting = false
        vm.pause()
        vm.pickLine(null)
        store.dispatch("Subtitles", SubtitleEdits.setWords(words))
    }
    if (s == null) {
        Text(
            "Words over your video, line after line, for people who watch without sound. Paste them once and style them all together.",
            style = MaterialTheme.typography.bodyMedium,
        )
        PopButton({ pasting = true }, Modifier.padding(top = 10.dp)) { Text("Add the words") }
        return@PanelSurface
    }
    val taps = tapping
    if (taps != null) {
        TapAlong(s.lines, taps, vm)
        return@PanelSurface
    }
    val picked by vm.pickedLine.collectAsStateWithLifecycle()
    val playhead by vm.playhead.collectAsStateWithLifecycle()
    // The picked line, else the one on screen, else the last one before it.
    val i = s.lines.indexOfFirst { it.id == picked }.takeIf { it >= 0 } ?: s.lines.indexOfLast { it.startMs <= playhead }.coerceAtLeast(0)
    val line = s.lines[i]
    fun go(to: Int) {
        val l = s.lines.getOrNull(to) ?: return
        vm.pause()
        vm.pickLine(l.id)
        vm.seek(l.startMs)
    }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    editing?.let { id ->
        val l = s.lines.firstOrNull { it.id == id }
        if (l != null) WordsDialog("Line ${s.lines.indexOf(l) + 1}", l.text, null, "Save", onDismiss = { editing = null }) { words ->
            editing = null
            store.dispatch("Subtitle words", SubtitleEdits.setText(id, words.trim()))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_chevron_left, "Line before", { go(i - 1) }, enabled = i > 0)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Line ${i + 1} of ${s.lines.size}  \u00b7  ${tenths(line.startMs)} to ${tenths(line.endMs)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(line.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        GtIconButton(UiR.drawable.gt_chevron_right, "Line after", { go(i + 1) }, enabled = i < s.lines.lastIndex)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.pause(); editing = line.id }) { Text("Edit") }
        OutlinedButton(onClick = { vm.pickLine(line.id); vm.playRange(line.startMs, line.endMs) }) { Text("Play") }
        OutlinedButton(onClick = { vm.pickLine(line.id); store.dispatch("Subtitle time", SubtitleEdits.setStart(line.id, line.startMs - NUDGE_MS)) }) { Text("Earlier") }
        OutlinedButton(onClick = { vm.pickLine(line.id); store.dispatch("Subtitle time", SubtitleEdits.setStart(line.id, line.startMs + NUDGE_MS)) }) { Text("Later") }
        OutlinedButton(onClick = {
            val id = newId()
            store.dispatch("Add subtitle", SubtitleEdits.addLine(id, "New line", playhead))
            if (store.project.value.subtitles?.lines?.any { it.id == id } == true) {
                vm.pickLine(id)
                editing = id
            }
        }, enabled = s.at(playhead) == null && playhead < project.timeline.durationMs) { Text("Add a line here") }
        OutlinedButton(onClick = { vm.pickLine(null); store.dispatch("Delete subtitle", SubtitleEdits.removeLine(line.id)) }) { Text("Delete") }
    }
    Text("Timing", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PopButton({ vm.startTapping(0) }, color = Pop.Butter) { Text("Tap along") }
        if (i > 0) OutlinedButton(onClick = { vm.startTapping(i) }) { Text("Tap from line ${i + 1}") }
        OutlinedButton(onClick = { store.dispatch("Subtitle times", SubtitleEdits.moveAll(-NUDGE_MS)) }) { Text("All earlier") }
        OutlinedButton(onClick = { store.dispatch("Subtitle times", SubtitleEdits.moveAll(NUDGE_MS)) }) { Text("All later") }
    }
    Text("Style", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
    val look = remember(s, project.palette) { SubtitleEdits.lookOf(project, s) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SubtitleLook.entries.forEach { l -> PopChip(l.label, { store.dispatch("Subtitle style", SubtitleEdits.setLook(l)) }, selected = l == look) }
    }
    val live = LiveEdit(store, "Subtitle style")
    val whole = project.slideSize.width * SubtitleEdits.SIZE_SHARE
    SliderRow("Size", s.style.size / whole, 0.6f..1.8f, { "${(it * 100).toInt()}%" }, { v -> live.update(SubtitleEdits.setSize(whole * v)) }, live::finish, default = 1f)
    SliderRow("Height", 1f - s.place, 0.08f..0.92f, { "${(it * 100).toInt()}%" }, { v -> live.update(SubtitleEdits.setPlace(1f - v)) }, live::finish, default = 1f - com.insula.gramtools.core.model.Subtitles.DEFAULT_PLACE)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Show subtitles", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = !s.hidden, onCheckedChange = { on -> store.dispatch(if (on) "Show subtitles" else "Hide subtitles", SubtitleEdits.setHidden(!on)) })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.pause(); pasting = true }) { Text("Change the words") }
        OutlinedButton(onClick = { vm.pause(); vm.pickLine(null); store.dispatch("Remove subtitles", SubtitleEdits.remove) }) { Text("Remove all") }
    }
}

/** Plays the design and starts the next line at each tap. */
@Composable
private fun TapAlong(lines: List<SubtitleLine>, taps: EditorViewModel.Tapping, vm: EditorViewModel) {
    val at = taps.first + taps.starts.size
    val said = lines.getOrNull(at - 1)?.takeIf { taps.starts.isNotEmpty() }
    Text(said?.text ?: "Listen, and tap when the first line below is said.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    PopButton(vm::tapLine, Modifier.fillMaxWidth().padding(vertical = 10.dp).height(72.dp), color = Pop.Butter) {
        Text(lines.getOrNull(at)?.text ?: "Done", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${taps.starts.size} of ${lines.size - taps.first} timed", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = vm::cancelTapping) { Text("Cancel") }
        OutlinedButton(onClick = vm::pause, enabled = taps.starts.isNotEmpty()) { Text("Stop and keep") }
    }
}

@Composable
private fun WordsDialog(title: String, start: String, note: String?, done: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(
                    words, { words = it.take(MOST_LETTERS) }, placeholder = { Text("Type or paste here") },
                    modifier = Modifier.fillMaxWidth().then(if (note != null) Modifier.height(220.dp) else Modifier),
                )
            }
        },
        confirmButton = { TextButton(enabled = words.isNotBlank(), onClick = { onDone(words) }) { Text(done) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** More words than any Reel could say. */
private const val MOST_LETTERS = 20_000

/** How far Earlier and Later move a line. */
private const val NUDGE_MS = 100L

/** "0:03.4" */
private fun tenths(ms: Long): String = "%d:%02d.%d".format(ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

private enum class LineGrip { NONE, START, END }

/** The subtitles on the timeline, a bar per line: tap one to pick it, then drag its ends to change when it shows. */
@Composable
internal fun SubtitleLane(project: Project, store: EditorStore, vm: EditorViewModel, playhead: State<Long>, view: State<TimelineWindow>, picked: String?, shownEnd: Long, onPick: (String) -> Unit) {
    val s = project.subtitles ?: return
    val colors = MaterialTheme.colorScheme
    val latest by rememberUpdatedState(s.lines)
    val chosen by rememberUpdatedState(picked)
    val live = LiveEdit(store, "Subtitle time")
    val measurer = rememberTextMeasurer()
    fun at(x: Float, width: Float): SubtitleLine? = latest.lastOrNull { l -> x >= view.value.x(l.startMs, width) - 8f && x <= view.value.x(l.endMs, width) + 8f }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (s.hidden) "Subtitles (off)" else "Subtitles", style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = if (picked != null) colors.primary else if (s.hidden) colors.onSurfaceVariant else colors.onSurface,
            modifier = Modifier.width(NAME_WIDTH).combinedClickable(onClickLabel = "Select a subtitle") {
                (latest.lastOrNull { it.startMs <= vm.playhead.value } ?: latest.firstOrNull())?.let { onPick(it.id) }
            },
        )
        Canvas(
            Modifier.weight(1f).height(TRACK_HEIGHT).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        at(o.x, size.width.toFloat())?.let {
                            vm.pause()
                            onPick(it.id)
                            vm.seek(it.startMs)
                        }
                    }
                }
                .pointerInput(Unit) {
                    var held: SubtitleLine? = null
                    var grip = LineGrip.NONE
                    var startX = 0f
                    // Lines that follow straight on when the drag begins share the moment they change.
                    // One that's only touched on the way stays as it was.
                    var together = false
                    detectSideDrag(
                        // The picked line's ends: any other slide scrolls the tracks.
                        takes = { o -> chosen != null && at(o.x, size.width.toFloat())?.id == chosen },
                        onStart = { o ->
                            val w = size.width.toFloat()
                            startX = o.x
                            grip = LineGrip.NONE
                            held = at(o.x, w)?.also { l ->
                                vm.pause()
                                onPick(l.id)
                                val x0 = view.value.x(l.startMs, w)
                                val x1 = view.value.x(l.endMs, w)
                                // The nearer end, from anywhere in its half of the bar.
                                grip = if (o.x - x0 <= x1 - o.x) LineGrip.START else LineGrip.END
                                val i = latest.indexOfFirst { it.id == l.id }
                                together = if (grip == LineGrip.START) latest.getOrNull(i - 1)?.endMs == l.startMs else latest.getOrNull(i + 1)?.startMs == l.endMs
                            }
                        },
                        onEnd = { live.finish() },
                        onMove = move@{ o ->
                        val l = held ?: return@move
                        val by = view.value.duration(o.x - startX, size.width.toFloat())
                        if (grip == LineGrip.START) live.update(SubtitleEdits.setStart(l.id, l.startMs + by, together))
                        if (grip == LineGrip.END) {
                            val next = latest.getOrNull(latest.indexOfFirst { it.id == l.id } + 1)
                            if (next != null && together) live.update(SubtitleEdits.setStart(next.id, l.endMs + by))
                            else live.update(SubtitleEdits.setTimes(l.id, l.startMs, l.endMs + by))
                        }
                        },
                    )
                },
        ) {
            val w = size.width
            val win = view.value
            val pad = 3.dp.toPx()
            val round = CornerRadius(4.dp.toPx())
            for (l in s.lines) {
                val x0 = win.x(l.startMs, w) + 0.75.dp.toPx()
                val x1 = win.x(l.endMs, w) - 0.75.dp.toPx()
                if (x1 < 0f || x0 > w) continue
                val bar = Size((x1 - x0).coerceAtLeast(2f), size.height - 2 * pad)
                drawRoundRect(Pop.Butter.copy(alpha = if (s.hidden) 0.25f else 0.8f), Offset(x0, pad), bar, round)
                // Its words, as far as they fit in the part that's in view.
                val from = x0.coerceAtLeast(0f) + 4.dp.toPx()
                val room = (x1.coerceAtMost(w) - from - 2.dp.toPx()).toInt()
                if (room > 14.dp.toPx()) {
                    val laid = measurer.measure(l.text, TextStyle(fontSize = 11.sp, color = Pop.Ink), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
                    drawText(laid, topLeft = Offset(from, (size.height - laid.size.height) / 2f))
                }
                if (l.id == picked) drawRoundRect(Pop.Ink, Offset(x0, pad), bar, round, style = Stroke(1.5.dp.toPx()))
            }
            drawPastEnd(win, shownEnd, colors.surfaceContainerLow.copy(alpha = 0.75f))
            val px = win.x(playhead.value, w)
            drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}
