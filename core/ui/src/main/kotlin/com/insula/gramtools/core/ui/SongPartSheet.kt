package com.insula.gramtools.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.SongAnalysis
import com.insula.gramtools.core.model.SongMoment
import com.insula.gramtools.core.model.SongMoments
import com.insula.gramtools.core.model.SongPart
import com.insula.gramtools.core.model.SongSound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Choose the part of a song that plays.
 *
 * Up close ([SongScroller]) the part sits in a fixed window and the song slides under it; below, the
 * whole song ([SongOverview]), where a touch puts the part. The parts worth using ([SongMoments]:
 * the part the song comes back to, a build-up, the loudest, the calmest) are one tap away, each
 * saying what it is; with [suggest] (a song just picked) the best one is chosen as soon as it's
 * found, unless something was chosen first. Whatever is chosen plays straight away, unless the
 * song was paused here; while the song is being slid it's quiet. The start and the
 * length have a stepper each, and the usual lengths are one tap (one that fits the design first,
 * named by [fitLabel]). [note] says what the part means for the design (e.g. how long each photo
 * shows); by default, how it fits [designMs]. [onPlay] loops the part, until [onStop], with
 * [position] polled for the moving line.
 *
 * The sheet itself can't be swiped away: that's too close to sliding the song. Leaving with a part
 * that was chosen but not used asks what to do with it, so it's never lost by accident.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongPartSheet(
    songMs: Long,
    sound: SongSound?,
    initial: SongPart,
    designMs: Long,
    onPlay: (fromMs: Long, toMs: Long) -> Unit,
    onStop: () -> Unit,
    position: () -> Long?,
    onUse: (SongPart) -> Unit,
    onCancel: () -> Unit,
    songName: String? = null,
    fitLabel: String = "Fit the design",
    note: ((partMs: Long) -> String?)? = null,
    suggest: Boolean = false,
    /** Its sound couldn't be read: there's nothing to wait for. */
    unreadable: Boolean = false,
) {
    val peaks = sound?.peaks
    val first = remember(initial, songMs) { initial.within(songMs) }
    var part by remember(first) { mutableStateOf(first) }
    var playing by remember { mutableStateOf(false) }
    // Paused with the button: choices stay quiet until Play is tapped.
    var quiet by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    // Something was chosen by hand: nothing changes it any more.
    var touched by remember { mutableStateOf(false) }
    var mark by remember { mutableStateOf<Long?>(null) }
    // The moving line follows playback, a display frame at a time.
    LaunchedEffect(playing) {
        if (!playing) {
            mark = null
            return@LaunchedEffect
        }
        while (true) withFrameNanos { mark = position() }
    }
    fun stop() {
        if (playing) onStop()
        playing = false
    }
    fun play() {
        onPlay(part.fromMs, part.toMs)
        playing = true
    }
    fun choose(p: SongPart) {
        touched = true
        part = p.within(songMs)
        if (!quiet) play()
    }
    fun leave() {
        stop()
        if (part == first || !touched) onCancel() else leaving = true
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Use the part you chose?") },
            text = { Text("${minutes(part.fromMs)} to ${minutes(part.toMs)} of the song would play.") },
            confirmButton = { Button(onClick = { onUse(part) }) { Text("Use it") } },
            dismissButton = { TextButton(onClick = onCancel) { Text("Don't use it") } },
        )
        return
    }
    val drawn = remember(peaks) { peaks?.let(SongAnalysis::drawn) }
    // Found for the length that fits the design, so they stay put while the length is changed.
    val moments by produceState<List<SongMoment>?>(null, sound, first.lengthMs) {
        value = sound?.let { s -> withContext(Dispatchers.Default) { SongMoments.find(s, first.lengthMs) } }
    }
    LaunchedEffect(moments) {
        val best = moments?.firstOrNull() ?: return@LaunchedEffect
        if (suggest && !touched) {
            part = SongPart(best.startMs, best.startMs + part.lengthMs).within(songMs)
            if (!quiet) play()
        }
    }
    ModalBottomSheet(
        onDismissRequest = ::leave,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Choose the part that plays", style = MaterialTheme.typography.titleLarge)
                    Text(
                        (songName ?: "Your song") + " \u00b7 " + minutes(songMs),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                PopIconButton(R.drawable.gt_close, "Close", ::leave)
            }
            // The parts worth using, each a tap away.
            if (part.lengthMs < songMs) {
                Text(
                    when {
                        unreadable -> "Slide the song to the part you want."
                        moments == null -> "Listening for the best parts\u2026"
                        else -> "Suggested parts"
                    },
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    moments.orEmpty().forEach { m ->
                        val p = SongPart(m.startMs, m.startMs + part.lengthMs).within(songMs)
                        PartCard(momentName(m.kind), minutes(p.fromMs), momentWhy(m), if (m.kind == SongMoment.Kind.BEST) Pop.Butter else Pop.Mint, part.fromMs == p.fromMs) { choose(p) }
                    }
                    PartCard("Beginning", "0:00", "From the first second", MaterialTheme.colorScheme.surfaceContainerLow, part.fromMs == 0L) { choose(SongPart(0L, part.lengthMs)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            SongScroller(
                songMs = songMs, loudness = drawn, part = part, markMs = mark,
                onStart = ::stop, onMoved = { touched = true; part = it }, onDone = { if (!quiet) play() },
            )
            // The waveform takes a moment to work out for a long song: a sweeping bar until it's there.
            androidx.compose.animation.AnimatedVisibility(
                peaks == null && !unreadable,
                enter = androidx.compose.animation.fadeIn(Motion.quick()),
                exit = androidx.compose.animation.fadeOut(Motion.medium()) + androidx.compose.animation.shrinkVertically(Motion.medium()),
            ) {
                PopProgressBar(null, Modifier.padding(top = 8.dp), color = Pop.Sky, height = 8.dp)
            }
            Text(
                "Slide the song left or right. The yellow window plays.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            Text("Whole song", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            SongOverview(
                songMs = songMs, loudness = drawn, part = part, markMs = mark,
                onStart = ::stop, onMoved = { touched = true; part = it }, onDone = { if (!quiet) play() },
            )
            // Where it starts, to the half second, and how long it plays, to the second.
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stepper(
                    "Starts at", clockTime(part.fromMs), Modifier.weight(1f),
                    "Start half a second earlier", part.fromMs > 0L, { choose(SongPart(part.fromMs - NUDGE_MS, part.toMs - NUDGE_MS)) },
                    "Start half a second later", part.toMs < songMs, { choose(SongPart(part.fromMs + NUDGE_MS, part.toMs + NUDGE_MS)) },
                )
                Stepper(
                    "Plays for", seconds(part.lengthMs), Modifier.weight(1f),
                    "One second shorter", part.lengthMs > SongPart.MIN_MS, { choose(SongPart(part.fromMs, part.toMs - STEP_MS)) },
                    "One second longer", part.lengthMs < songMs, { choose(SongPart(part.fromMs, part.toMs + STEP_MS)) },
                )
            }
            // Lengths: the one that fits the design first, then the usual Reel lengths.
            val lengths = buildList {
                if (designMs > 0L) add(designMs.coerceAtMost(songMs) to fitLabel)
                listOf(15_000L, 30_000L, 60_000L, 90_000L).filter { it < songMs && it != designMs }.forEach { add(it to seconds(it)) }
                if (songMs in 1L..WHOLE_MS && songMs > designMs) add(songMs to "Whole song")
            }
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                lengths.forEach { (ms, words) ->
                    PopChip(words, { choose(SongPart(part.fromMs, part.fromMs + ms)) }, selected = part.lengthMs == ms)
                }
            }
            val said = note?.invoke(part.lengthMs) ?: designNote(designMs, part.lengthMs)
            if (said != null) {
                Text(
                    said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = {
                        quiet = playing
                        if (playing) stop() else play()
                    },
                    modifier = Modifier.height(52.dp),
                ) {
                    Icon(painterResource(if (playing) R.drawable.gt_pause else R.drawable.gt_play_arrow), contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (playing) "Pause" else "Play")
                }
                Button(onClick = { stop(); onUse(part) }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Use this part") }
            }
        }
    }
}

/** A part worth using: its [name], where it starts and [why] it's suggested. */
@Composable
private fun PartCard(name: String, at: String, why: String, color: androidx.compose.ui.graphics.Color, on: Boolean, onClick: () -> Unit) {
    val ink = if (color == MaterialTheme.colorScheme.surfaceContainerLow) MaterialTheme.colorScheme.onSurface else Pop.Ink
    PopCard(Modifier.width(148.dp).fillMaxHeight().semantics { selected = on }, color = color, shape = MaterialTheme.shapes.medium, onClick = onClick) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, modifier = Modifier.weight(1f))
                if (on) Icon(painterResource(R.drawable.gt_check), null, Modifier.size(18.dp), tint = ink)
            }
            Text(at, style = MaterialTheme.typography.labelLarge, color = ink)
            Text(why, style = MaterialTheme.typography.bodySmall, color = ink, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

private fun momentName(kind: SongMoment.Kind): String = when (kind) {
    SongMoment.Kind.BEST -> "\u2605 Best part"
    SongMoment.Kind.BUILD -> "Build-up"
    SongMoment.Kind.ENERGY -> "Full energy"
    SongMoment.Kind.CALM -> "Calm"
}

private fun momentWhy(m: SongMoment): String = when (m.kind) {
    SongMoment.Kind.BEST -> if (m.times > 1) "The song plays it ${if (m.times == 2) "twice" else "${m.times} times"}" else "It stands out most"
    SongMoment.Kind.BUILD -> "It lifts after ${((m.liftMs + 500L) / 1000L).coerceAtLeast(1L)} s"
    SongMoment.Kind.ENERGY -> "The loudest part"
    SongMoment.Kind.CALM -> "The gentlest part"
}

/** A value with its name over it, and a button on either side to make it smaller or bigger. */
@Composable
private fun Stepper(
    name: String, value: String, modifier: Modifier,
    lessLabel: String, canLess: Boolean, onLess: () -> Unit,
    moreLabel: String, canMore: Boolean, onMore: () -> Unit,
) {
    PopCard(modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GtIconButton(R.drawable.gt_remove, lessLabel, onLess, enabled = canLess)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
            GtIconButton(R.drawable.gt_add, moreLabel, onMore, enabled = canMore)
        }
    }
}

/** How far the start's buttons move it. */
private const val NUDGE_MS = 500L

/** How much the length's buttons change it. */
private const val STEP_MS = 1_000L

/** A song up to this long (a Reel's longest) can play whole with one tap. */
private const val WHOLE_MS = 180_000L

/** "1:05": a moment in a song, to the second. */
private fun minutes(ms: Long): String = clockTime(ms).substringBefore('.')

/** "15 s", "7.5 s". */
private fun seconds(ms: Long): String = if (ms % 1000L == 0L) "${ms / 1000L} s" else "%.1f s".format(ms / 1000f)

/** What a part means for a design of [designMs] (0: none, nothing to say). */
private fun designNote(designMs: Long, partMs: Long): String? = when {
    designMs <= 0L -> null
    partMs > designMs + 50L -> "The design is ${seconds(designMs)}, so the song stops after ${seconds(designMs)} of this part."
    partMs < designMs - 50L -> "The design is ${seconds(designMs)}: the music ends ${seconds(designMs - partMs)} before it does."
    else -> null
}
